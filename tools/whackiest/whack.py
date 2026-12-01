#!/usr/bin/env python3
"""wHACKiest entry point: run from any repository, e.g. `python3 tools/whackiest/whack.py suggest`."""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

from whack.cli import main  # noqa: E402

if __name__ == "__main__":
    sys.exit(main())
