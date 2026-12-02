#!/bin/sh
# Observability dashboard (separate service): live requests, errors, latency and devices from the Home Hub.
cd "$(dirname "$0")" && exec .venv/bin/python -m observability.server
