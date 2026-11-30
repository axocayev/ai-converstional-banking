#!/usr/bin/env python3
"""Create private local credentials, or append missing EPIC configuration keys."""
import argparse
import os
from pathlib import Path
import secrets


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--upgrade', action='store_true', help='Append missing keys; preserve all existing values')
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[1]
    path = root / '.env'
    defaults = {}
    for line in (root / '.env.example').read_text().splitlines():
        if line.strip() and not line.startswith('#'):
            key, value = line.split('=', 1)
            defaults[key] = secrets.token_urlsafe(32) if value == 'CHANGE_ME' else value
    if args.upgrade and path.exists():
        existing = {line.split('=', 1)[0] for line in path.read_text().splitlines() if line.strip() and not line.startswith('#')}
        missing = {key: value for key, value in defaults.items() if key not in existing}
        with path.open('a') as file:
            if missing:
                file.write('\n# Additional local development configuration\n')
                file.writelines(f'{key}={value}\n' for key, value in missing.items())
        path.chmod(0o600)
        print(f'Added {len(missing)} missing keys to private .env; existing values were preserved.')
        return
    try:
        with open(path, 'x', opener=lambda p, flags: os.open(p, flags, 0o600)) as file:
            file.write('# Private local development configuration. Never commit this file.\n')
            file.writelines(f'{key}={value}\n' for key, value in defaults.items())
    except FileExistsError:
        raise SystemExit('.env already exists; refusing to overwrite it. Use --upgrade to append missing keys.')
    print('Created private .env with random development credentials. Read login passwords only from that file.')


if __name__ == '__main__':
    main()
