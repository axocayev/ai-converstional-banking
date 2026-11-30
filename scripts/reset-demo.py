#!/usr/bin/env python3
"""Explicit local demo reset. Deletes only the named MiniBank Compose project's volumes."""
import argparse
import subprocess
import sys
from pathlib import Path
ROOT = Path(__file__).resolve().parents[1]
def run(*args):
    subprocess.run(args, cwd=ROOT, check=True)
def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--confirm-delete-minibank-data', action='store_true', help='Required: permanently erase local MiniBank demo data')
    args = parser.parse_args()
    if not args.confirm_delete_minibank_data:
        parser.error('Review docs/demo-guide.md, then pass --confirm-delete-minibank-data to erase local demo data')
    run('docker','compose','--project-name','minibank','config','--quiet')
    run('docker','compose','--project-name','minibank','down','--volumes','--remove-orphans')
    run('docker','compose','--project-name','minibank','up','--build','-d','--wait','--wait-timeout','600')
    for script in ['provision-dev-realm.py','seed-dev-customers.py','seed-dev-accounts.py']:
        run(sys.executable,str(ROOT/'scripts'/script))
if __name__ == '__main__': main()
