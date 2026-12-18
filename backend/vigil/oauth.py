"""OAuth 2.1 for AI agents, as the MCP authorization spec asks, so an AI app needs only the address <base>/mcp.

Apps register themselves (RFC 7591) as public clients and must use PKCE. There is no password: the page asks for the OmniPay
number, and the owner approves in the app with their face or fingerprint, after checking that it shows the page's 4-digit code.
Codes and tokens are random strings; only their hashes are kept. Refresh tokens change every time they are used.
"""
from __future__ import annotations

import base64
import hashlib
import html
import os
import re
import secrets
from typing import Annotated
from urllib.parse import urlencode, urlsplit, urlunsplit

from fastapi import APIRouter, Body, Form, Query, Request
from fastapi.responses import HTMLResponse, JSONResponse, RedirectResponse
from pydantic import BaseModel, Field

from vigil import db, push
from vigil.access import Conn, hashed, limit, plain_phone
from vigil.agents import SCOPES, clean_name, disconnect
from vigil.config import RULES

router = APIRouter()
RULE = RULES["agents"]
NO_STORE = {"Cache-Control": "no-store", "Pragma": "no-cache"}
# Never a place a redirect could run code or read files; plain http only back to the same computer.
BAD_SCHEMES = {"javascript", "data", "file", "vbscript", "about", "blob", "filesystem", "http", "https", "ftp", "ws", "wss"}
WHAT = {
    "balance": ("আপনার ব্যালেন্স দেখা", "See your balance"),
    "history": ("আপনার লেনদেন দেখা", "See your transactions"),
    "payments": ("টাকা পাঠানো ও রিচার্জের অনুরোধ করা। প্রতিটি আপনি অ্যাপে অনুমোদন করবেন", "Ask to send money and recharge. You approve each one in the app"),
}


def base(request: Request) -> str:
    """Where this server is reached. Behind Render's proxy, uvicorn's --proxy-headers makes the request say https."""
    return os.getenv("PUBLIC_URL", "").strip().rstrip("/") or str(request.base_url).rstrip("/")


# ---- Finding out how to connect ----

@router.get("/.well-known/oauth-protected-resource")
@router.get("/.well-known/oauth-protected-resource/mcp")
def resource_metadata(request: Request):
    limit(request)
    url = base(request)
    return {"resource": f"{url}/mcp", "authorization_servers": [url], "scopes_supported": list(SCOPES), "bearer_methods_supported": ["header"], "resource_name": "OmniPay"}


@router.get("/.well-known/oauth-authorization-server")
def server_metadata(request: Request):
    limit(request)
    url = base(request)
    return {
        "issuer": url, "authorization_endpoint": f"{url}/oauth/authorize", "token_endpoint": f"{url}/oauth/token",
        "registration_endpoint": f"{url}/oauth/register", "revocation_endpoint": f"{url}/oauth/revoke",
        "response_types_supported": ["code"], "grant_types_supported": ["authorization_code", "refresh_token"],
        "code_challenge_methods_supported": ["S256"], "token_endpoint_auth_methods_supported": ["none"],
        "revocation_endpoint_auth_methods_supported": ["none"], "scopes_supported": list(SCOPES),
    }


def redirect_ok(uri: object) -> bool:
    """https anywhere, http only to this computer (localhost), or an app's own scheme (RFC 8252). Never a fragment."""
    if not isinstance(uri, str) or not 0 < len(uri) <= 2000 or "#" in uri or not uri.isprintable() or " " in uri:
        return False
    try:
        u = urlsplit(uri)
        host = u.hostname
    except ValueError:
        return False
    if u.scheme == "https":
        return bool(host)
    if u.scheme == "http":
        return host in ("localhost", "127.0.0.1", "::1")
    return bool(re.fullmatch(r"[a-z][a-z0-9+.-]*", u.scheme)) and u.scheme not in BAD_SCHEMES and bool(u.netloc or u.path)


def _error(error: str, description: str, status: int = 400) -> JSONResponse:
    return JSONResponse({"error": error, "error_description": description}, status, headers=NO_STORE)


@router.post("/oauth/register", status_code=201)
def register(request: Request, c: Conn, body: Annotated[dict, Body()]):
    """Dynamic client registration for public clients: no secret, PKCE instead."""
    limit(request, "register", most=20, seconds=3600)
    uris = body.get("redirect_uris")
    if not isinstance(uris, list) or not 1 <= len(uris) <= 10 or not all(redirect_ok(u) for u in uris):
        return _error("invalid_redirect_uri", "Give 1 to 10 redirect_uris: https, http on localhost, or an app's own scheme")
    name = clean_name(body.get("client_name") if isinstance(body.get("client_name"), str) else None)
    ident = secrets.token_urlsafe(18)
    at = c.execute("INSERT INTO agent_clients (id, name, redirect_uris) VALUES (%s, %s, %s) RETURNING extract(epoch FROM created_at)::bigint AS at",
                   (ident, name, uris)).fetchone()["at"]
    return JSONResponse({
        "client_id": ident, "client_name": name, "redirect_uris": uris, "grant_types": ["authorization_code", "refresh_token"],
        "response_types": ["code"], "token_endpoint_auth_method": "none", "client_id_issued_at": at}, 201, headers=NO_STORE)


# ---- The page where the owner connects an agent ----

class Ask(BaseModel):
    client_id: str = Field("", max_length=100)
    redirect_uri: str = Field("", max_length=2000)
    response_type: str = Field("", max_length=40)
    code_challenge: str = Field("", max_length=200)
    code_challenge_method: str = Field("", max_length=20)
    scope: str = Field("", max_length=300)
    state: str = Field("", max_length=1000)
    resource: str = Field("", max_length=2000)


class AskWithPhone(Ask):
    phone: str = Field("", max_length=40)


def _with(url: str, **params: str | None) -> str:
    u = urlsplit(url)
    more = urlencode({k: v for k, v in params.items() if v})
    return urlunsplit(u._replace(query=f"{u.query}&{more}" if u.query else more))


def _check(c: db.Connection, a: Ask) -> dict | HTMLResponse | RedirectResponse:
    """A bad client or redirect address gets an error page: sending anyone to an address nobody checked would help phishing."""
    client = c.execute("SELECT * FROM agent_clients WHERE id = %s", (a.client_id,)).fetchone()
    if not client:
        return _gone("এই AI অ্যাপটি চেনা যায়নি।", "This AI app isn't known here. Connect it again from the app.", 400)
    redirect = a.redirect_uri or (client["redirect_uris"][0] if len(client["redirect_uris"]) == 1 else "")
    if redirect not in client["redirect_uris"]:
        return _gone("ফেরার ঠিকানাটি মেলেনি।", "The address to go back to doesn't match this AI app.", 400)

    def fail(error: str, description: str) -> RedirectResponse:
        return RedirectResponse(_with(redirect, error=error, error_description=description, state=a.state), 303)
    if a.response_type != "code":
        return fail("unsupported_response_type", "Only response_type=code")
    if a.code_challenge_method != "S256" or not re.fullmatch(r"[A-Za-z0-9_-]{43}", a.code_challenge):
        return fail("invalid_request", "PKCE with code_challenge_method=S256 is required")
    asked = a.scope.split() or list(SCOPES)
    if any(s not in SCOPES for s in asked):
        return fail("invalid_scope", "Scopes: " + " ".join(SCOPES))
    return {"client": client, "redirect_uri": redirect, "scopes": [s for s in SCOPES if s in asked], "ask": a}


@router.get("/oauth/authorize")
def authorize(a: Annotated[Ask, Query()], request: Request, c: Conn):
    limit(request, "authorize_page", most=60, seconds=600)
    checked = _check(c, a)
    return _phone_page(checked) if isinstance(checked, dict) else checked


@router.post("/oauth/authorize")
def ask_owner(a: Annotated[AskWithPhone, Form()], request: Request, c: Conn):
    """Sends the request to the owner's app. It works only if they approve it there, so knowing someone's number is not enough."""
    limit(request, "authorize", most=10, seconds=600)
    checked = _check(c, a)
    if not isinstance(checked, dict):
        return checked
    phone = plain_phone(a.phone)
    if not re.fullmatch(r"01[3-9]\d{8}", phone):
        return _phone_page(checked, ("১১ অঙ্কের মোবাইল নম্বর লিখুন, যেমন 01712345678।", "Type an 11-digit mobile number, like 01712345678."), 422)
    if not c.execute("SELECT 1 FROM people WHERE phone = %s FOR UPDATE", (phone,)).fetchone():  # the lock keeps the hourly count honest
        return _phone_page(checked, ("এই নম্বরে কোনো OmniPay অ্যাকাউন্ট নেই।", "No OmniPay account uses this number."), 404)
    recent = c.execute("SELECT count(*) n FROM agent_requests WHERE owner = %s AND kind = 'link' AND created_at > now() - interval '1 hour'", (phone,)).fetchone()["n"]
    if recent >= RULE["link_requests_per_hour"]:
        return _phone_page(checked, ("এই অ্যাকাউন্টে অনেকবার চেষ্টা হয়েছে। এক ঘণ্টা পরে আবার চেষ্টা করুন।", "Too many tries for this account. Try again in an hour."), 429)
    code, ticket = f"{secrets.randbelow(10_000):04d}", secrets.token_urlsafe(32)
    ident = c.execute(
        "INSERT INTO agent_requests (owner, kind, agent, client_id, code, scopes, ticket_hash, redirect_uri, challenge, state, expires_at) "
        "VALUES (%s, 'link', %s, %s, %s, %s, %s, %s, %s, %s, now() + make_interval(mins => %s)) RETURNING id",
        (phone, checked["client"]["name"], a.client_id, code, checked["scopes"], hashed(ticket), checked["redirect_uri"], a.code_challenge,
         a.state or None, RULE["request_minutes"])).fetchone()["id"]
    push.agent_request(phone, ident, "link", checked["client"]["name"], RULE["request_minutes"])
    return _waiting_page(ticket, code)


def _outcome(c: db.Connection, ticket: str) -> tuple[str, dict | None, str | None]:
    """(pending | approved | denied | gone, the request, where to send the browser). The code is handed over once."""
    r = c.execute("SELECT *, expires_at <= now() AS late FROM agent_requests WHERE ticket_hash = %s AND kind = 'link' FOR UPDATE", (hashed(ticket),)).fetchone()
    if not r:
        return "gone", None, None
    if r["status"] == "pending" and r["late"]:
        c.execute("UPDATE agent_requests SET status = 'expired' WHERE id = %s", (r["id"],))
        r["status"] = "expired"
    if r["status"] == "pending":
        return "pending", r, None
    if r["status"] == "approved":
        code = secrets.token_urlsafe(32)
        c.execute("INSERT INTO agent_tokens (hash, link_id, kind, challenge, redirect_uri, expires_at) VALUES (%s, %s, 'code', %s, %s, now() + interval '5 minutes')",
                  (hashed(code), r["link_id"], r["challenge"], r["redirect_uri"]))
        c.execute("UPDATE agent_requests SET status = 'done' WHERE id = %s", (r["id"],))
        return "approved", r, _with(r["redirect_uri"], code=code, state=r["state"])
    if r["status"] in ("declined", "expired", "failed", "cancelled"):
        return "denied", r, _with(r["redirect_uri"], error="access_denied", state=r["state"])
    return "gone", r, None


@router.get("/oauth/authorize/status")
def status(request: Request, c: Conn, ticket: Annotated[str, Query(max_length=100)] = ""):
    """The waiting page asks this every 2 seconds."""
    limit(request, "authorize_status", most=120, seconds=60)
    state, _, url = _outcome(c, ticket)
    return JSONResponse({"status": state, **({"redirect": url} if url else {})}, headers=NO_STORE)


@router.get("/oauth/authorize/wait")
def check_again(request: Request, c: Conn, ticket: Annotated[str, Query(max_length=100)] = ""):
    """The waiting page's button, for browsers without JavaScript."""
    limit(request, "authorize_status", most=120, seconds=60)
    state, r, url = _outcome(c, ticket)
    if url:
        return RedirectResponse(url, 303)
    if state == "pending":
        return _waiting_page(ticket, r["code"], still=True)
    return _gone("এই অনুরোধটি আর নেই।", "This request is finished or no longer exists. Start again from your AI app.", 410)


# ---- Tokens ----

class TokenAsk(BaseModel):
    grant_type: str = Field("", max_length=40)
    code: str = Field("", max_length=200)
    code_verifier: str = Field("", max_length=200)
    redirect_uri: str = Field("", max_length=2000)
    client_id: str = Field("", max_length=100)
    refresh_token: str = Field("", max_length=200)


class Revocation(BaseModel):
    token: str = Field("", max_length=200)
    token_type_hint: str = Field("", max_length=40)


def _client_id(request: Request, given: str) -> str:
    """Public clients send client_id in the form. Some send it as HTTP Basic, with an empty secret."""
    kind, _, value = request.headers.get("authorization", "").partition(" ")
    if not given and kind.lower() == "basic":
        try:
            return base64.b64decode(value).decode().partition(":")[0]
        except ValueError:
            return ""
    return given


def _pkce_ok(verifier: str, challenge: str | None) -> bool:
    if not challenge or not re.fullmatch(r"[A-Za-z0-9._~-]{43,128}", verifier):
        return False
    made = base64.urlsafe_b64encode(hashlib.sha256(verifier.encode()).digest()).decode().rstrip("=")
    return secrets.compare_digest(made, challenge)


def _tokens(c: db.Connection, link_id: str, scopes: list[str]) -> JSONResponse:
    access, refresh = secrets.token_urlsafe(32), secrets.token_urlsafe(32)
    c.execute("DELETE FROM agent_tokens WHERE link_id = %s AND expires_at < now()", (link_id,))
    c.execute("INSERT INTO agent_tokens (hash, link_id, kind, expires_at) VALUES "
              "(%s, %s, 'access', now() + make_interval(mins => %s)), (%s, %s, 'refresh', now() + make_interval(days => %s))",
              (hashed(access), link_id, RULE["access_minutes"], hashed(refresh), link_id, RULE["refresh_days"]))
    return JSONResponse({"access_token": access, "token_type": "Bearer", "expires_in": RULE["access_minutes"] * 60,
                         "refresh_token": refresh, "scope": " ".join(scopes)}, headers=NO_STORE)


@router.post("/oauth/token")
def token(t: Annotated[TokenAsk, Form()], request: Request, c: Conn):
    """Answers are returned, not raised, so a code or refresh token is used up even when the request fails."""
    limit(request, "token", most=60, seconds=600)
    client_id = _client_id(request, t.client_id)
    if t.grant_type not in ("authorization_code", "refresh_token"):
        return _error("unsupported_grant_type", "authorization_code or refresh_token")
    secret, kind = (t.code, "code") if t.grant_type == "authorization_code" else (t.refresh_token, "refresh")
    found = c.execute(
        "DELETE FROM agent_tokens t USING agent_links l WHERE t.hash = %s AND t.kind = %s AND l.id = t.link_id "
        "RETURNING t.link_id, t.challenge, t.redirect_uri, t.expires_at > now() AS fresh, l.client_id, l.scopes, l.revoked_at IS NULL AS live",
        (hashed(secret), kind)).fetchone()  # used once, whatever happens next
    if not found or not found["fresh"] or not found["live"] or found["client_id"] != client_id:
        return _error("invalid_grant", "Unknown, used, expired or revoked, or for another client")
    if kind == "code" and (t.redirect_uri not in ("", found["redirect_uri"]) or not _pkce_ok(t.code_verifier, found["challenge"])):
        return _error("invalid_grant", "The code_verifier or redirect_uri doesn't match")
    return _tokens(c, found["link_id"], found["scopes"])


@router.post("/oauth/revoke")
def revoke(r: Annotated[Revocation, Form()], request: Request, c: Conn):
    """Revoking the refresh token disconnects the agent; revoking an access token ends only that token."""
    limit(request, "token", most=60, seconds=600)
    found = c.execute("DELETE FROM agent_tokens WHERE hash = %s AND kind <> 'code' RETURNING link_id, kind", (hashed(r.token),)).fetchone()
    if found and found["kind"] == "refresh":
        disconnect(c, found["link_id"])
    return JSONResponse({}, headers=NO_STORE)


# ---- Pages: large text, both languages, work with a screen reader and without JavaScript ----

STYLE = """
:root{color-scheme:light dark;--p:#296A48;--on-p:#FFF;--pc:#AEF2C6;--on-pc:#085231;--s:#F6FBF4;--on-s:#171D19;--v:#404942;--c:#EAEFE8;--o:#717972;--ec:#FFDAD6;--on-ec:#93000A}
@media (prefers-color-scheme:dark){:root{--p:#92D5AB;--on-p:#003920;--pc:#085231;--on-pc:#AEF2C6;--s:#0F1511;--on-s:#DFE4DD;--v:#C0C9C0;--c:#1B211D;--o:#8A938B;--ec:#93000A;--on-ec:#FFDAD6}}
body{margin:0;padding:1rem;background:var(--c);color:var(--on-s);font:1.25rem/1.6 system-ui,"Noto Sans Bengali",sans-serif}
main{max-width:36rem;margin:1rem auto;padding:1.75rem;background:var(--s);border-radius:28px}
h1{font-size:2rem;line-height:1.3;margin:0 0 1rem}h1 span{display:block}
p,li{margin:.5rem 0}[lang=en]{color:var(--v)}
label{display:block;font-weight:600;margin:1.5rem 0 .5rem}label span{display:block}
input{box-sizing:border-box;width:100%;font:inherit;font-size:1.75rem;letter-spacing:.05em;padding:.75rem 1rem;border:2px solid var(--o);border-radius:16px;background:var(--s);color:var(--on-s)}
input:focus{outline:3px solid var(--p);outline-offset:2px;border-color:var(--p)}
button{font:inherit;font-weight:600;min-height:3.5rem;padding:.75rem 2rem;margin-top:1.5rem;border:0;border-radius:999px;background:var(--p);color:var(--on-p);cursor:pointer}
button:hover{filter:brightness(1.1)}button:focus-visible{outline:3px solid var(--on-s);outline-offset:3px}
.code{font-size:3.5rem;font-weight:700;letter-spacing:.3em;text-align:center;padding:1rem;margin:1rem 0;border-radius:20px;background:var(--pc);color:var(--on-pc)}
.alert{padding:1rem;border-radius:16px;background:var(--ec);color:var(--on-ec)}.alert [lang=en]{color:inherit}
.sr{position:absolute;width:1px;height:1px;overflow:hidden;clip-path:inset(50%);white-space:nowrap}
"""
HEADERS = {**NO_STORE, "X-Frame-Options": "DENY", "Referrer-Policy": "no-referrer",
           "Content-Security-Policy": "default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'"}


def _two(bn: str, en: str, tag: str = "p", attrs: str = "") -> str:
    return f'<{tag}{attrs}><span lang="bn">{html.escape(bn)}</span> <span lang="en">{html.escape(en)}</span></{tag}>'


def _page(body: str, status: int = 200, data: str = "") -> HTMLResponse:
    return HTMLResponse(
        '<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">'
        f'<title>OmniPay</title><style>{STYLE}</style></head><body><main{data}>{body}</main></body></html>', status, headers=HEADERS)


def _gone(bn: str, en: str, status: int) -> HTMLResponse:
    return _page(_two("যুক্ত করা গেল না", "Can't connect", "h1") + _two(bn, en, attrs=' class="alert" role="alert"'), status)


def _phone_page(checked: dict, problem: tuple[str, str] | None = None, status: int = 200) -> HTMLResponse:
    a = checked["ask"]
    hidden = "".join(f'<input type="hidden" name="{k}" value="{html.escape(v)}">' for k, v in a.model_dump(exclude={"phone"}).items() if v)
    if not a.redirect_uri:
        hidden += f'<input type="hidden" name="redirect_uri" value="{html.escape(checked["redirect_uri"])}">'
    wants = "".join(_two(*WHAT[s], "li") for s in checked["scopes"])
    agent = html.escape(checked["client"]["name"])
    body = (
        _two("OmniPay-র সাথে যুক্ত করুন", "Connect to OmniPay", "h1")
        + f'<p><strong>{agent}</strong> <span lang="bn">যা করতে চায়:</span> <span lang="en">wants to:</span></p><ul>{wants}</ul>'
        + _two("আপনি ফোনে অনুমোদন না দিলে কিছুই হবে না।", "Nothing happens until you approve it on your phone.")
        + (_two(*problem, attrs=' class="alert" role="alert"') if problem else "")
        + f'<form method="post" action="/oauth/authorize">{hidden}'
        + '<label for="phone"><span lang="bn">আপনার OmniPay মোবাইল নম্বর</span><span lang="en">Your OmniPay mobile number</span></label>'
        + '<input id="phone" name="phone" type="tel" inputmode="tel" autocomplete="tel" required maxlength="20" placeholder="01XXXXXXXXX" aria-describedby="hint">'
        + _two("১১ অঙ্ক, যেমন 01712345678", "11 digits, like 01712345678", attrs=' id="hint"')
        + '<button type="submit"><span lang="bn">এগিয়ে যান</span> · <span lang="en">Continue</span></button></form>')
    return _page(body, status)


WAIT_SCRIPT = """<script>
const t=document.querySelector('main').dataset.ticket,s=document.getElementById('status');
const say={approved:['অনুমোদন হয়েছে। ফিরে যাচ্ছি…','Approved. Going back…'],denied:['অনুমোদন দেওয়া হয়নি। ফিরে যাচ্ছি…','Not approved. Going back…'],
gone:['এই অনুরোধটি আর নেই। AI অ্যাপ থেকে আবার শুরু করুন।','This request no longer exists. Start again from your AI app.']};
function show(k){s.innerHTML='<span lang="bn">'+say[k][0]+'</span> <span lang="en">'+say[k][1]+'</span>'}
function poll(){fetch('/oauth/authorize/status?ticket='+encodeURIComponent(t),{cache:'no-store'}).then(r=>r.json()).then(j=>{
if(j.redirect){show(j.status);location.replace(j.redirect)}else if(j.status==='pending'){setTimeout(poll,2000)}else{show('gone')}
}).catch(()=>setTimeout(poll,4000))}
setTimeout(poll,2000);
</script>"""


def _waiting_page(ticket: str, code: str, still: bool = False) -> HTMLResponse:
    news = ("এখনো অনুমোদন হয়নি।", "Not approved yet.") if still else ("অনুমোদনের অপেক্ষায়…", "Waiting for your approval…")
    body = (
        _two("ফোনে অনুমোদন দিন", "Approve on your phone", "h1")
        + _two("ফোনে OmniPay খুলুন এবং মুখ বা আঙুলের ছাপ দিয়ে অনুমোদন দিন। দেখে নিন অ্যাপে এই কোডটি আছে কিনা:",
               "Open OmniPay on your phone and approve with your face or fingerprint. Check that the app shows this code:")
        + f'<p class="code"><span aria-hidden="true">{code}</span><span class="sr">{" ".join(code)}</span></p>'
        + _two("কোড না মিললে অনুমোদন দেবেন না।", "If the code is different, don't approve.")
        + _two(*news, attrs=' id="status" role="status" aria-live="polite"')
        + f'<form method="get" action="/oauth/authorize/wait"><input type="hidden" name="ticket" value="{html.escape(ticket)}">'
        + '<button type="submit"><span lang="bn">আবার দেখুন</span> · <span lang="en">Check again</span></button></form>'
        + WAIT_SCRIPT)
    return _page(body, data=f' data-ticket="{html.escape(ticket)}"')
