"""Read debug storage snapshots; public restore backups never need this resolver."""
import hashlib
import json
import re


def checksum(history):
    """One digest over the archives of a divided history: StorageRecoverySnapshot.checksum."""
    return hashlib.sha256('\n'.join(history).encode()).hexdigest()


def resolve_snapshot(data, read_private, preferences_name='open_factor'):
    """The history is one archive, or a list of them from newest to oldest."""
    if 'storageHistoryChecksum' not in data and 'storageHistory' not in data:
        return data
    keys = data.get('storageHistory', [])
    divided = isinstance(keys, list)
    keys = keys if isinstance(keys, list) else [keys]
    if not all(isinstance(key, str) and re.fullmatch(r'[0-9a-f]{64}', key) for key in keys):
        raise ValueError('Invalid history archive identity')
    if not keys or data.get('storageHistoryChecksum') != (checksum(keys) if divided else None):
        raise ValueError('The list of archives is damaged')
    owner = hashlib.sha256(preferences_name.encode('utf-8')).hexdigest()
    history = []
    for key in keys:
        contents = read_private(f'files/workout-history/{owner}/{key}.json')
        if isinstance(contents, str):
            contents = contents.encode('utf-8')
        if hashlib.sha256(contents).hexdigest() != key:
            raise ValueError('History archive checksum mismatch')
        piece = json.loads(contents)
        if not isinstance(piece, list):
            raise ValueError('History archive must contain a list')
        history += piece
    return {k: v for k, v in data.items() if k not in ('storageHistory', 'storageHistoryChecksum')} | {'history': history}


def snapshot_data(root, adb, package='org.openfactor.app'):
    data = json.loads(next(node.text for node in root if node.get('name') == 'data'))
    return resolve_snapshot(data, lambda path: adb('exec-out', 'run-as', package, 'cat', path, raw=True))
