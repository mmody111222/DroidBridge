#!/usr/bin/env node
/**
 * DroidBridge Stdio-to-HTTP MCP Bridge
 * Connects any stdio MCP client (Muse, Instinct, Antigravity, Claude Desktop, Cursor)
 * directly to your DroidBridge Android device over LAN, Tailscale, or Cloudflare Tunnel.
 *
 * Usage:
 *   DROIDBRIDGE_URL="http://192.168.1.10:8765" DROIDBRIDGE_TOKEN="DB-XXXX" node droidbridge-mcp.mjs
 *   or:
 *   node droidbridge-mcp.mjs https://xxxx.trycloudflare.com DB-XXXX
 */

import readline from "node:readline";

const baseUrl = (process.argv[2] || process.env.DROIDBRIDGE_URL || "").replace(/\/+$/, "");
const token = (process.argv[3] || process.env.DROIDBRIDGE_TOKEN || "").trim();

if (!baseUrl || !token) {
  process.stderr.write("Usage: DROIDBRIDGE_URL=<url> DROIDBRIDGE_TOKEN=<token> node droidbridge-mcp.mjs\n");
  process.exit(1);
}

const rl = readline.createInterface({ input: process.stdin, crlfDelay: Infinity });

rl.on("line", async (line) => {
  const trimmed = line.trim();
  if (!trimmed) return;

  let reqId = null;
  try {
    const parsed = JSON.parse(trimmed);
    reqId = parsed.id ?? null;
    // Ignore notifications without id if server doesn't need response
    const resp = await fetch(`${baseUrl}/mcp`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "Authorization": `Bearer ${token}`
      },
      body: trimmed
    });
    const text = await resp.text();
    if (reqId !== null) {
      process.stdout.write(text.trim() + "\n");
    }
  } catch (err) {
    if (reqId !== null) {
      const errorPayload = {
        jsonrpc: "2.0",
        id: reqId,
        error: { code: -32000, message: `DroidBridge connection failed: ${err.message}` }
      };
      process.stdout.write(JSON.stringify(errorPayload) + "\n");
    }
  }
});
