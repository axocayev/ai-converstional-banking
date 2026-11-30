#!/usr/bin/env python3
"""Run synthetic demo journeys against an already seeded local Compose stack."""
import subprocess
import sys
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
for name in ['smoke-auth.py','smoke-customers.py','smoke-ledger.py','smoke-cards.py','smoke-transfers.py','smoke-loans.py','smoke-deposits.py']:
    subprocess.run([sys.executable,str(ROOT/'scripts'/name)],cwd=ROOT,check=True)
print('All demo API journeys passed.')
