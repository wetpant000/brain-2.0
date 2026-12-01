#!/bin/sh
# Home Hub: AI models + MCP tools + encrypted vault. Shows a pairing QR code.
cd "$(dirname "$0")" && exec .venv/bin/python -m hub.server
