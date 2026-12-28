#!/usr/bin/env python3
"""Build a disposable r160 candidate pair; never write a release artifact."""
import hashlib
import io
import json
import re
import sys
import zipfile
from pathlib import Path

CORE_SOURCE = '426d9a6bcd9f2085c0483ff8880ec8819e602b4a'
CORE_SHA = 'cb29686b9bfc0641d5e845abcd4e2485303c043942c02c2ae0b9bdd68fc7f4ee'
BUNDLE_SHA = '7c8f13f81dfe2ffa87240a312059222148460a91fedba3f3afffcaf63f7af040'
BUNDLE_TRANSPORT_SHA = 'b85dd8ae02d90c156afa5b9da91404109a8286c1e65261f06a4596b79f4c314e'
NETWORK_SOURCE = '411416714c0d257a54193610f20f72067258bf09'
NETWORK_SHA = 'b2f04a094db65f81d8878b3c3c747bfe0401dd52c19e160152b59d4adb7712fa'
NETWORK_NAME = 'SF_Networks1.0.71.jar'
NETWORK_BASELINE_NAME = 'SF_Networks1.0.70.jar'
MAGIC_BASELINE_NAME = 'SF_MagicExpansion1.1.23.jar'
MAGIC_NAME = 'SF_MagicExpansion1.1.25.jar'
BUNDLE_NAME = 'SF_Addons_1.21.11-26.3.zip'
CORE_NAME = 'Slimefun-Legacy4.1.83.jar'


def sha(data):
    return hashlib.sha256(data).hexdigest()


def archive(data):
    with zipfile.ZipFile(io.BytesIO(data)) as z:
        names = z.namelist()
        assert len(names) == len(set(names)) and z.testzip() is None
        assert all(Path(n).name == n and n not in ('', '.', '..') for n in names)
        return {n: z.read(n) for n in names}


def exact_artifact(path, name, expected, transport=None):
    data = path.read_bytes()
    if sha(data) != expected:
        if transport is not None:
            assert sha(data) == transport, (name, 'transport digest mismatch')
        files = archive(data)
        assert set(files) == {name}, (name, 'unexpected transport members')
        data = files[name]
    assert sha(data) == expected, (name, 'raw digest mismatch')
    return data


def verify_jar(data, expected_plugin, expected_version):
    with zipfile.ZipFile(io.BytesIO(data)) as z:
        names = z.namelist()
        assert len(names) == len(set(names)) and z.testzip() is None
        desc = z.read('plugin.yml').decode('utf-8')
        assert re.search(r'(?m)^name:\s*[\'\"]?' + re.escape(expected_plugin) + r'[\'\"]?\s*$', desc)
        assert re.search(r'(?m)^version:\s*[\'\"]?' + re.escape(expected_version) + r'[\'\"]?\s*$', desc)
        assert not any(n.startswith(('audit/', 'org/junit/', 'org/mockbukkit/')) for n in names)


def prepare(core_path, bundle_path, network_path, magic_path, source, out):
    if not __debug__:
        raise RuntimeError('Pair qualification requires assertions')
    assert re.fullmatch('[0-9a-f]{40}', source)
    core = exact_artifact(core_path, CORE_NAME, CORE_SHA)
    with zipfile.ZipFile(io.BytesIO(core)) as z:
        assert z.testzip() is None
        assert f'git.source.commit={CORE_SOURCE}' in z.read('git.properties').decode().splitlines()
    baseline = exact_artifact(bundle_path, BUNDLE_NAME, BUNDLE_SHA, BUNDLE_TRANSPORT_SHA)
    network = exact_artifact(network_path, NETWORK_NAME, NETWORK_SHA)
    magic = magic_path.read_bytes()
    if len(network) != 1932100:
        raise ValueError('Unexpected exact Networks raw JAR length')
    verify_jar(network, 'Networks', '1.0.71')
    with zipfile.ZipFile(io.BytesIO(network)) as jar:
        parser = jar.read('com/balugaq/netex/api/enums/MinecraftReleaseVersion.class')
        if sha(parser) != '1678cbcc8746f0fc2d6a6b6eb70d63b1c7d96962bffb8e054463b455a6576699':
            raise ValueError('Unexpected corrected Networks parser bytes')

    verify_jar(magic, 'magicexpansion', '1.1.25')
    members = archive(baseline)
    manifest = json.loads(members['SF_ADDON_MANIFEST.json'])
    assert manifest['bundle_revision'] == 160 and manifest['core_source_commit'] == CORE_SOURCE
    rows = manifest['addons']
    assert len(rows) == len({r['repository'] for r in rows}) == len({r['jar'] for r in rows}) == 45
    assert {n for n in members if n.endswith('.jar')} == {r['jar'] for r in rows}
    assert all(sha(members[r['jar']]) == r['sha256'] for r in rows)
    assert sorted(members['SHA256SUMS.txt'].decode().splitlines()) == sorted(
        f"{r['sha256']}  {r['jar']}" for r in rows)
    candidates = {
        'wickidcow/SF_NetworksExp': (NETWORK_NAME, '5f1823ef3bfdf48dd7138fc8dff76f68d3062c51',
                                    NETWORK_SOURCE, network, 885859534),
        'wickidcow/SF_MagicExpansion': (MAGIC_NAME, '015fe33d409f873fb1d31f0a09734f89277edf31',
                                       source, magic, None),
    }
    unchanged = {r['jar']: members[r['jar']] for r in rows if r['repository'] not in candidates}
    assert len(unchanged) == 43
    for row in rows:
        if row['repository'] not in candidates:
            continue
        name, previous, commit, data, release_asset = candidates[row['repository']]
        old_name = NETWORK_BASELINE_NAME if name == NETWORK_NAME else MAGIC_BASELINE_NAME
        old_version = '1.0.70' if name == NETWORK_NAME else '1.1.23'
        assert row['jar'] == old_name and row['commit'] == previous and row['version'] == old_version
        if old_name != name:
            assert name not in members
            del members[old_name]
        # Remove release/build evidence belonging to the replaced official JAR.
        for key in ('published_artifact', 'published_api_version', 'source_build_sha256',
                    'storage_pair_receipt', 'platform_support_evidence'):
            row.pop(key, None)
        row.update(commit=commit, jar=name, source_jar=name,
                   version='1.0.71' if name == NETWORK_NAME else '1.1.25', sha256=sha(data))
        if release_asset is not None:
            row['fixture_release'] = {'tag': 'v1.0.71', 'asset': release_asset}
        else:
            row['experimental_candidate'] = {'publication': 'NOT_PUBLISHED', 'artifact': None}
        members[name] = data
    manifest['item_catalog_audit'] = {'publication': 'NOT_PUBLISHED', 'baseline_revision': 160,
                                      'baseline_bundle_sha256': BUNDLE_SHA, 'core_sha256': CORE_SHA,
                                      'networks_source': NETWORK_SOURCE, 'magic_source': source}
    members['SF_ADDON_MANIFEST.json'] = (json.dumps(manifest, indent=2) + '\n').encode()
    members['SHA256SUMS.txt'] = ''.join(sorted(
        f'{sha(data)}  {name}\n' for name, data in members.items() if name.endswith('.jar'))).encode()
    members['COMPATIBILITY.txt'] += b'\nDisposable r160 experimental pair; NOT an official release.\n'
    out.mkdir(parents=True, exist_ok=True)
    (out / CORE_NAME).write_bytes(core)
    with zipfile.ZipFile(out / 'item-audit-bundle.zip', 'w', zipfile.ZIP_DEFLATED) as z:
        for name, data in sorted(members.items()):
            z.writestr(zipfile.ZipInfo(name, (2026, 12, 5, 0, 0, 0)), data, zipfile.ZIP_DEFLATED)
    actual = archive((out / 'item-audit-bundle.zip').read_bytes())
    assert len([n for n in actual if n.endswith('.jar')]) == 45
    assert all(actual[n] == b for n, b in unchanged.items())
    assert NETWORK_BASELINE_NAME not in actual and MAGIC_BASELINE_NAME not in actual
    assert actual[NETWORK_NAME] == network and actual[MAGIC_NAME] == magic
    final_rows = json.loads(actual['SF_ADDON_MANIFEST.json'])['addons']
    assert {n for n in actual if n.endswith('.jar')} == {r['jar'] for r in final_rows}
    assert {(r['jar'], r['version'], r['commit']) for r in final_rows if r['repository'] in candidates} == {
        (NETWORK_NAME, '1.0.71', NETWORK_SOURCE), (MAGIC_NAME, '1.1.25', source)}
    assert all(sha(actual[r['jar']]) == r['sha256'] for r in final_rows)
    assert sorted(actual['SHA256SUMS.txt'].decode().splitlines()) == sorted(
        f"{r['sha256']}  {r['jar']}" for r in final_rows)
    print('R160_PAIR_PREPARATION_PASS: 43 other addons byte-identical; released Networks and candidate MagicExpansion')


if __name__ == '__main__':
    assert len(sys.argv) == 7
    prepare(*(Path(p) for p in sys.argv[1:5]), sys.argv[5], Path(sys.argv[6]))
