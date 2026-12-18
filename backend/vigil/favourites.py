"""People the owner pays often. The app puts them first when choosing whom to pay, and the assistant knows them by name."""
from __future__ import annotations

from fastapi import APIRouter, HTTPException
from pydantic import BaseModel

from vigil import db, wallet
from vigil.access import FOR_APP, Conn, Phone
from vigil.config import RULES
from vigil.wallet import Mine, Name

router = APIRouter()


class Favourite(BaseModel):
    phone: Phone
    name_bn: Name
    name_en: Name


def listed(c: db.Connection, my: wallet.Me) -> list[dict]:
    rows = c.execute("SELECT phone, name_bn, name_en FROM favourites WHERE owner = %s ORDER BY created_at", (my.owner,)).fetchall()
    return [{**r, "on_omnipay": wallet.on_omnipay(c, my, r["phone"])} for r in rows]


@router.put("/v1/me/favourites", dependencies=FOR_APP)
def add(f: Favourite, c: Conn, my: Mine):
    """Adds one, or renames it. Any number can be a favourite, with or without OmniPay."""
    if f.phone == my.phone:
        raise HTTPException(409, {"reason": "self"})
    wallet.ensure(c, my.owner, my.phone)
    c.execute("SELECT 1 FROM wallets WHERE owner = %s FOR UPDATE", (my.owner,))
    if not c.execute("UPDATE favourites SET name_bn = %s, name_en = %s WHERE owner = %s AND phone = %s", (f.name_bn, f.name_en, my.owner, f.phone)).rowcount:
        if c.execute("SELECT count(*) n FROM favourites WHERE owner = %s", (my.owner,)).fetchone()["n"] >= RULES["favourites"]["most"]:
            raise HTTPException(409, {"reason": "too_many_favourites"})
        c.execute("INSERT INTO favourites (owner, phone, name_bn, name_en) VALUES (%s, %s, %s, %s)", (my.owner, f.phone, f.name_bn, f.name_en))
    return wallet.snapshot(c, my)


@router.delete("/v1/me/favourites/{phone}", dependencies=FOR_APP)
def remove(phone: Phone, c: Conn, my: Mine):
    c.execute("DELETE FROM favourites WHERE owner = %s AND phone = %s", (my.owner, phone))
    return wallet.snapshot(c, my)
