# DroidBridge

All-in-one Android remote control & AI-agent bridge combining live screen mirroring, MP4 screen recording, full Accessibility device control, Termux-style shell/files, Tailscale detection, and instant Cloudflare Tunnel access in a single **Start** button.

## Features
- **One-Tap Start**: Displays `LAN IP:Port`, Tailscale IP (if active), optional `trycloudflare.com` public tunnel URL, QR code, and rotating Access Token.
- **Full Device Control (Accessibility)**: Tap, long-press, swipe, pinch, scroll, Arabic & English text input, system navigation keys, full UI hierarchy tree inspection, tap-by-text/id, launch any app, open any Settings screen.
- **Screen Mirroring & Recording (MediaProjection)**: Real-time WebSocket JPEG stream with configurable FPS/quality/scale, instant screenshots, and MP4 screen recording with in-browser download.
- **Termux-Style Shell & File Manager**: Execute shell commands, browse/upload/download `/sdcard` files, 2-way clipboard sync, and active notifications viewer.
- **Built-in MCP Server (`/mcp`)**: Direct control for **Muse**, **Instinct**, **Antigravity**, Claude, and any MCP-compatible AI agent (18 native Android tools including vision screenshots and UI tree dumps).
- **Zero Cloudflare Build Minutes**: Built 100% on Public GitHub Actions and direct-uploaded to Cloudflare Pages (`wrangler pages deploy`) as static assets.

## Connecting AI Agents (Muse / Instinct / Antigravity)

### Option 1: Direct Streamable HTTP MCP
```json
{
  "mcpServers": {
    "droidbridge": {
      "url": "https://<your-tunnel>.trycloudflare.com/mcp",
      "headers": {
        "Authorization": "Bearer DB-XXXXXXXXXX"
      }
    }
  }
}
```

### Option 2: Stdio MCP Bridge (`mcp-bridge/droidbridge-mcp.mjs`)
```json
{
  "mcpServers": {
    "droidbridge": {
      "command": "node",
      "args": ["mcp-bridge/droidbridge-mcp.mjs"],
      "env": {
        "DROIDBRIDGE_URL": "http://192.168.1.10:8765",
        "DROIDBRIDGE_TOKEN": "DB-XXXXXXXXXX"
      }
    }
  }
}
```

## Architecture
- `android-app/`: Native Kotlin + Jetpack Compose Android application with embedded Ktor CIO HTTP/WS/MCP server.
- `web-ui/`: Responsive bilingual (Arabic/English), Dark/Light static web console (served both offline from the phone APK and online from Cloudflare Pages).
- `mcp-bridge/`: Zero-dependency Node.js stdio MCP bridge.
- `.github/workflows/ci-cd.yml`: Automated APK builder (including Android NDK `cloudflared` compilation) + zero-build-minute Cloudflare Pages direct deploy.
