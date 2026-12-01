#!/bin/sh
# Pendant camera + mic: the laptop captures when the Wokwi pendant is tapped.
cd "$(dirname "$0")" && exec .venv/bin/python -m pendant.sensor
