# AI agents: using OmniPay from Claude and other AI apps

OmniPay has an MCP server. MCP is how AI apps such as Claude connect to other services. Once connected, an AI app can check your balance and history, and ask to send money or recharge a phone for you.

**It can only ask.** Nothing is paid until you approve it in the OmniPay app with your face or fingerprint.

## The address

OmniPay's **AI agent** page shows it, with buttons to copy and share it. The assistant reads it out if you ask "how do I connect Claude?".

| Server | Address |
|---|---|
| The team's server | `https://omnipay-vigil.onrender.com/mcp` |
| Your own computer | `http://localhost:8000/mcp` |

The team's server sleeps when nobody uses it. If connecting fails at first, wait half a minute and try again.

You need an OmniPay account with a face or fingerprint set up. The demo account can't connect AI apps.

## Connecting

### Claude (claude.ai and the desktop app)

1. Open **Settings → Connectors → Add custom connector**.
2. Name it `OmniPay` and paste the address.
3. Press **Connect**. A page opens. Type your OmniPay mobile number.
4. The page shows a 4-digit code. Open OmniPay on your phone. The request from Claude pops up in the assistant; accessibility mode reads it aloud with its code.
5. **Check that the codes are the same.** Then say "yes" or tap **Approve**, and show your face or fingerprint.
6. The page goes back to Claude by itself.

### Claude Code

```bash
claude mcp add --transport http omnipay https://omnipay-vigil.onrender.com/mcp
```

Then type `/mcp` in Claude Code, pick `omnipay` and choose to sign in. A browser opens with the same page as above.

### MCP Inspector

For testing the server.

```bash
npx @modelcontextprotocol/inspector
```

Choose **Streamable HTTP**, paste the address and press **Connect**. It goes through the same page. You can then list the tools and try them.

## What it can do

An AI app asks for these when it connects, and OmniPay reads them out before you approve. For now, approving allows all it asked for; to take them away, disconnect it.

| Permission | What it allows | Tools |
|---|---|---|
| Always | Check whether a number has OmniPay, and what OmniPay knows about it (safe, caution, danger or blocked) | `check_number` |
| Balance | See your balance | `get_balance` |
| Transactions | See your recent transactions | `list_transactions` |
| Payments | Ask to send money to an OmniPay account, or to recharge any mobile number | `send_money`, `mobile_recharge`, `get_request_status`, `cancel_request` |

## How a payment works

1. You tell the AI app, for example: "Send 500 taka to 01712345678 for rent."
2. It asks OmniPay. OmniPay checks the payment for fraud and against your limits and balance. If it can't be made, the AI app is told why straight away.
3. While OmniPay is open, the request pops up in the assistant; accessibility mode reads it aloud, with any warning first, then who asked, the amount and the number, and the contact name if you have one. It is also on the AI agent page. If OmniPay is closed, a notification says the app is waiting (turn notifications on in Settings, on the AI agent page, or by saying "allow notifications"). Tap it to open OmniPay; nothing can be approved from the notification itself.
4. Say "yes", "okay" or "no", or tap. A yes then needs your face or fingerprint. From ৳5,000 only your fingerprint works. Your PIN never works for AI requests.
5. The AI app waits up to 45 seconds. If you take longer, it checks again when you tell it you are done.

## Safety

- **Nothing moves without your face or fingerprint** in the app.
- **Requests expire** after 5 minutes if you don't answer.
- **An AI app can only send money to OmniPay accounts,** though you yourself can send to any number from the app. Recharges can go to any number.
- **The usual rules apply:** the same fraud checks and limits as payments you make yourself.
- **Check the code.** An AI app chooses its own name, so the name alone proves nothing. Only approve a connection if you started it and the code matches.
- **An AI app can have 3 requests waiting at once,** and you get at most 5 connection requests an hour.
- **Disconnect any time** in the app. The AI app loses access at once. Deleting your account also disconnects everything.
- Starting over with the sample data keeps your connections.

## For developers

The endpoints, the approval steps and the limits are in [`backend/README.md`](../backend/README.md#ai-agents). The code is in `backend/vigil/oauth.py`, `mcp_server.py` and `agents.py`. The limits are under `agents:` in `backend/thresholds.yaml`.
