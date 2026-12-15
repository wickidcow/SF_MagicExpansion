"""Build disposable v84 test fixtures from immutable release and CI artifacts."""
import hashlib
import io
import json
from pathlib import Path
import subprocess
import sys
import zipfile

sys.path.insert(0, str(Path('legacy-validation').resolve()))
from scripts.r158_official_addons import verify_binary

if not __debug__:
    raise RuntimeError('Assertions required')
pins = [["Slimefun-Legacy",49184497179,"3cb1302d8965ab8142cd633b852faf8c93bfdbee",16705329253,"abe1f478594a3d65d165fe87a77147a6116c07b0084b093f6c01129a9d1a6403","Slimefun-Legacy4.1.84.jar"],["Slimefun-Legacy",49184497178,"3cb1302d8965ab8142cd633b852faf8c93bfdbee",16706498208,"5b3a033b8ec20ae531d6c3ab6d8a69200fec1d8d100c255be472552109ca1514","SF_Addons_1.21.11-26.3.zip"],["SF_NetworksExp",49429582359,"95cd17f501789accbb220de0167e5bdf90c6aeeb",16827988958,"b2f04a094db65f81d8878b3c3c747bfe0401dd52c19e160152b59d4adb7712fa","SF_Networks1.0.71.jar"],["SF_NetworksExp",49429589279,"95cd17f501789accbb220de0167e5bdf90c6aeeb",16829251103,"b2f04a094db65f81d8878b3c3c747bfe0401dd52c19e160152b59d4adb7712fa","SF_Networks1.0.71.jar"],["SF_NetworksExp",49423506513,"dea3dc07588498f526aeb9ab32caecd7a8df425d",16824724915,"b2f04a094db65f81d8878b3c3c747bfe0401dd52c19e160152b59d4adb7712fa","SF_Networks1.0.71.jar"]]
updates = json.loads(r'''[
  {
    "repository": "wickidcow/SF_AlchimiaVitae",
    "slug": "alchimiavitae",
    "artifact_base": "AlchimiaVitae",
    "tag": "v1.0.8",
    "source_commit": "4ef4a5e8bc5d3e15dd3eda8e84e3266104f60705",
    "source_tree": "c063c306b9fb650b9175c885668d4494ef3b9477",
    "release_id": 480726322,
    "release_target": "4ef4a5e8bc5d3e15dd3eda8e84e3266104f60705",
    "asset_id": 876010211,
    "asset": "SF_AlchimiaVitae1.0.8.jar",
    "jar": "SF_AlchimiaVitae1.0.8.jar",
    "bytes": 84970,
    "sha256": "8e5ace5f38c007078051064ade7fe2d76be49374cd4c13a5f3793e9e9e76bbb6",
    "descriptor": "plugin.yml",
    "plugin_name": "AlchimiaVitae",
    "plugin_version": "1.0.8",
    "main_class": "me.apeiros.alchimiavitae.AlchimiaVitae",
    "api_version": "1.21",
    "folia_declared": false
  },
  {
    "repository": "wickidcow/SF_Galactifun",
    "slug": "galactifun",
    "artifact_base": "Galactifun",
    "tag": "v1.0.10",
    "source_commit": "e06bc9efc2f3c069c47f90a5c706d086d47c6de7",
    "source_tree": "6fe7d38c379bd3b6cf3a2a567e70552dc9b72e67",
    "release_id": 468633392,
    "release_target": "e06bc9efc2f3c069c47f90a5c706d086d47c6de7",
    "asset_id": 830200430,
    "asset": "SF_Galactifun1.0.10.jar",
    "jar": "SF_Galactifun1.0.10.jar",
    "bytes": 1522423,
    "sha256": "97239f8c111ac3420c136b2a84204cd27ab44c3798591eb6a56a62dbc47d6002",
    "descriptor": "plugin.yml",
    "plugin_name": "Galactifun",
    "plugin_version": "1.0.10",
    "main_class": "io.github.addoncommunity.galactifun.Galactifun",
    "api_version": "1.21.11",
    "folia_declared": false
  },
  {
    "repository": "wickidcow/SF_JustEnoughGuide",
    "slug": "justenoughguide",
    "artifact_base": "JustEnoughGuide",
    "tag": "v2.1.77",
    "source_commit": "fe45eaab3d4be604c29c4cc448516c7e9358ba50",
    "source_tree": "9f65376cb2c83793b7d89083ae2cf81726b494f8",
    "release_id": 473038547,
    "release_target": "fe45eaab3d4be604c29c4cc448516c7e9358ba50",
    "asset_id": 847895037,
    "asset": "SF_JustEnoughGuide2.1.77.jar",
    "jar": "SF_JustEnoughGuide2.1.77.jar",
    "bytes": 5391220,
    "sha256": "d7bec135ae3dcd982a8daee9a0ed8e9950bca91a8d277bcff97562e3b73d4b74",
    "descriptor": "plugin.yml",
    "plugin_name": "JustEnoughGuide",
    "plugin_version": "2.1.77",
    "main_class": "com.balugaq.jeg.implementation.JustEnoughGuide",
    "api_version": "1.17",
    "folia_declared": false
  }
]''')
audit = Path('audit')
out = audit / 'current'
out.mkdir(exist_ok=True)


def sha(data):
    return hashlib.sha256(data).hexdigest()


def gh(path, asset=False):
    cmd = ['gh', 'api', path]
    if asset:
        cmd += ['-H', 'Accept: application/octet-stream']
    return subprocess.check_output(cmd, timeout=180)


def artifact(pin):
    repo, run, source, aid, digest, name = pin
    base = 'repos/wickidcow/' + repo + '/actions/'
    result = json.loads(gh(base + 'runs/' + str(run)))
    assert result['head_sha'] == source and result['conclusion'] == 'success'
    raw = gh(base + 'artifacts/' + str(aid) + '/zip')
    assert sha(raw) == digest, (repo, aid, sha(raw))
    with zipfile.ZipFile(io.BytesIO(raw)) as z:
        if z.namelist() == [name]:
            raw = z.read(name)
    print(name, aid, len(raw), sha(raw), flush=True)
    return raw


core, baseline, network, review, before = map(artifact, pins)
assert network == review == before
(audit / pins[0][-1]).write_bytes(core)
with zipfile.ZipFile(io.BytesIO(core)) as z:
    assert z.testzip() is None
    assert any('git.source.commit=' + s in z.read('git.properties').decode().splitlines()
               for s in (pins[0][2], 'f4898309dc09da438c4d385c77259a923257399e'))
with zipfile.ZipFile(io.BytesIO(baseline)) as z:
    assert len(set(z.namelist())) == len(z.namelist())
    assert all(Path(n).name == n and n not in ('.', '..') for n in z.namelist())
    files = {n: z.read(n) for n in z.namelist()}
manifest = json.loads(files['SF_ADDON_MANIFEST.json'])
assert manifest['bundle_revision'] == 160
assert manifest['core_source_commit'] in (pins[0][2], 'f4898309dc09da438c4d385c77259a923257399e')
rows = {r['repository']: r for r in manifest['addons']}
lock = json.loads(Path('legacy-validation/compatibility/r160-official-addon-releases.json').read_text())
assert len(rows) == len(manifest['addons']) == len(lock['releases']) == 45
assert set(n for n in files if n.endswith('.jar')) == {r['jar'] for r in rows.values()}
for old in lock['releases']:
    row = rows[old['repository']]
    assert row['commit'] == old['source_commit'] and row['jar'] == old['jar']
    assert row['sha256'] == old['sha256'] == sha(files[row['jar']]), row['repository']


def replace(repo, name, version, source, data):
    row = rows[repo]
    del files[row['jar']]
    assert name not in files
    files[name] = data
    row.clear()
    row.update(repository=repo, jar=name, source_jar=name, commit=source,
               version=version, sha256=sha(data), qualification_only=True)


for pin in updates:
    base = 'repos/' + pin['repository'] + '/releases/'
    rel = json.loads(gh(base + 'tags/' + pin['tag']))
    assert rel['id'] == pin['release_id'] and rel['target_commitish'] == pin['source_commit']
    assert not rel['draft'] and not rel['prerelease']
    data = gh(base + 'assets/' + str(pin['asset_id']), True)
    verify_binary(data, pin)
    print('VERIFIED', pin['jar'], len(data), sha(data), flush=True)
    replace(pin['repository'], pin['jar'], pin['plugin_version'], pin['source_commit'], data)

network_pin = next(r.copy() for r in lock['releases'] if r['slug'] == 'networksexp')
network_pin.update(plugin_version='1.0.71', bytes=len(network), sha256=sha(network), asset=pins[2][-1])
verify_binary(network, network_pin)
replace(network_pin['repository'], pins[2][-1], '1.0.71', pins[2][2], network)
magic_name = 'SF_MagicExpansion1.1.24.jar'
# Keep the exact published Magic control from 49431535988 separate.
# Cross-check the PR binary against the canonical JAR used in the native two-JVM test.
magic = ['SF_MagicExpansion', 49442121779, '86ca6fd11ca898d7ad717611a726f3aa6c546635', 16834716378, '06d3017a872f72d75fdb7daac258f2eab782bae10c71fa2036fc5bc0640dadc2', 'SF_MagicExpansion1.1.24.jar']
native = ['SF_MagicExpansion', 49441595825, 'eb1d6c7437e653398f1ca7ca2eb584b9d838824a', 16833119943, '06d3017a872f72d75fdb7daac258f2eab782bae10c71fa2036fc5bc0640dadc2', 'SF_MagicExpansion1.1.24.jar']


def contents(raw):
    with zipfile.ZipFile(io.BytesIO(raw)) as jar:
        assert len(set(jar.namelist())) == len(jar.namelist()) and jar.testzip() is None
        return {n: sha(jar.read(n)) for n in jar.namelist() if not n.endswith('/')}


candidate = artifact(magic)
assert candidate == artifact(native)
print("MAGIC_NATIVE_AND_PR_BYTE_MATCH", sha(candidate), flush=True)
magic_pin = next(r.copy() for r in lock['releases'] if r['slug'] == 'magicexpansion')
assert magic_pin['jar'] == 'SF_MagicExpansion1.1.23.jar' and magic_name not in files
magic_pin.update(plugin_version='1.1.24', bytes=len(candidate), sha256=sha(candidate),
                 asset=magic_name, jar=magic_name)
verify_binary(candidate, magic_pin)
payload = contents(candidate)
for label, other in [('rebuilt', (Path('target') / magic_name).read_bytes())]:
    same = contents(other)
    changed = [key for key in sorted(set(payload) | set(same)) if payload.get(key) != same.get(key)]
    assert not changed, (label, changed[:25])
    print('MAGIC_PAYLOAD_MATCH', label, len(payload), 'entries', sum(k.endswith('.class') for k in payload))
pins.extend([magic, native])
for mode in ('candidate',):
    if mode == 'candidate':
        replace('wickidcow/SF_MagicExpansion', magic_name, '1.1.24',
                magic[2], candidate)
    assert 'SF_MagicExpansion1.1.23.jar' not in files and files[magic_name] == candidate
    manifest.update(build_mode='qualification-only', release_eligible=False,
                    magic_mode=mode, qualification_inputs=pins)
    files['SF_ADDON_MANIFEST.json'] = json.dumps(manifest, indent=2).encode()
    files['SHA256SUMS.txt'] = ''.join(sorted(sha(data) + '  ' + name + '\n'
        for name, data in files.items() if name.endswith('.jar'))).encode()
    files['COMPATIBILITY.txt'] = b'Nonpublishing v84 validation only.\n'
    assert len(set(r['jar'] for r in rows.values())) == 45
    assert all(sha(files[r['jar']]) == r['sha256'] for r in rows.values())
    (out / (mode + '.json')).write_bytes(files['SF_ADDON_MANIFEST.json'])
    with zipfile.ZipFile(audit / (mode + '.zip'), 'w', zipfile.ZIP_DEFLATED) as z:
        for name, data in sorted(files.items()):
            z.writestr(name, data)
    print('V84_FIXTURE_READY', mode, sha(files[magic_name]))
