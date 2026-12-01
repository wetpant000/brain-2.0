#!/bin/sh
# Pair the pendant: shows the QR for the phone and writes the Wokwi sketch with the key.
cd "$(dirname "$0")" && exec .venv/bin/python -m pendant.pair
