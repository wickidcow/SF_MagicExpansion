"""Disposable two-release handoff. No server path arguments and no publication."""
from pathlib import Path
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import zipfile

HERE = Path(__file__).resolve().parent
TOP = Path.cwd().resolve()
sys.path.insert(0, str(TOP / "networks/scripts"))
import native_drawer_doctor_probe as owner
sys.path.insert(0, str(TOP / 'core/scripts/runtime/energy_location_capacity'))
from compare_native_nbt import compare

OLD = TOP / "published"
CURRENT = TOP / "candidate"
COPY = TOP / "stopped-backup"
RESTORED = TOP / "restored"
PROBE = "NativeDrawerDoctorProbe.jar"
MAP = "plugins/Slimefun/item-models.yml"
DB = "plugins/Networks/CargoStorageUnits.db"
CANARY = "plugins/native-drawer-doctor-quantum-template.bin"
NAME = "drawer-doctor-disposable"
BLOCKS = "data-storage/Slimefun/block-storage.db"
JAVA = Path(os.environ["JAVA_HOME"]) / "bin"
SOURCE = "95cd17f501789accbb220de0167e5bdf90c6aeeb"
BUILD = os.environ['PAPER_TARGET']
BASELINE = os.environ.get('NETWORKS_BASELINE', 'standalone-v70')
HISTORICAL = {'standalone-v70': 'v70.jar', 'shipped-r158': 'v68.jar'}[BASELINE]
INPUTS = {
    'v83.jar': '1be90c31dd69f42c3508e81b5575d38c57cdc12a9aa03923cf4d6774d1dc5f73',
    HISTORICAL: {'v68.jar': '04284122540edffd9dbc3f204e568cbef6584254a897ab8b70aaed997de040d6',
                 'v70.jar': 'c5cdedb21ca013bfde37e2b345255b725c95c7fde04a562e7942d5897ea9c436'}[HISTORICAL],
    'v84.jar': 'abe1f478594a3d65d165fe87a77147a6116c07b0084b093f6c01129a9d1a6403',
    'v71.jar': 'b2f04a094db65f81d8878b3c3c747bfe0401dd52c19e160152b59d4adb7712fa',
    'paper-old.jar': owner.PAPER_PINS['26.3-273'],
    'paper-new.jar': owner.PAPER_PINS[BUILD],
    'networks/scripts/native_drawer_doctor_probe.py': 'a72d3970cdd47178c8bca7043173e2fe12dd32437ae6a20e7e5b547189f12d0d',
    'networks/tests/runtime/NativeDrawerDoctorProbe.java': 'e13ef3eab5ebdf0f06f1556aca69e655029bb8953e0e4a61e151efccfd94c983',
}
require = owner.require
sha = owner.sha
run_server = owner.boot
audit = {'inputs': INPUTS, 'processes': {}, 'ledger': {}, 'worlds': {}, 'probe': {}}


def verify_shipped_bundle():
    # Validate every jar before loading only the Networks jar that actually shipped.
    sys.path.insert(0, str(TOP / 'core'))
    from scripts.r158_official_addons import verify_records
    archive = TOP / 'r158.zip'
    path = TOP / 'core/compatibility/r158-official-addon-releases.json'
    require(sha(archive) == 'b6a65dbd382c49fa054284a52b44fc1ab4440b129e6f114bca5db0fe410d56e3',
            'Wrong public v83 archive')
    require(sha(path) == 'ee14bd1c94532b156e9757abc9ef39461ad4c9171607439beb2692a6153ad574',
            'Unexpected historical release lock')
    lock = json.loads(path.read_bytes())
    with zipfile.ZipFile(archive) as bundle:
        names = bundle.namelist()
        require(len(names) == len(set(names)) and bundle.testzip() is None, 'Corrupt or ambiguous v83 archive')
        require({name for name in names if name.endswith('.jar')} == {r['jar'] for r in lock['releases']},
                'Shipped addon set changed')
        manifest = json.loads(bundle.read('SF_ADDON_MANIFEST.json'))
        verify_records(manifest, lock, bundle.read, require_complete=True)
        item = 'SF_Networks1.0.68.jar'
        with (TOP / HISTORICAL).open('xb') as out:
            out.write(bundle.read(item))
    audit['shipped'] = dict(archive_sha256=sha(archive), release_asset=825095969,
                            revision=manifest['bundle_revision'], jars=len(manifest['addons']), selected=item)
    print('SHIPPED_RELEASE_VERIFIED', audit['shipped'], flush=True)


def prepare_old(new):
    OLD.mkdir()
    for file in ('bukkit.yml', 'eula.txt', 'server.properties'):
        shutil.copyfile(new / file, OLD / file)
    shutil.copyfile(TOP / 'paper-old.jar', OLD / 'server.jar')
    if BUILD == '26.3-273':
        for name in ('cache', 'libraries', 'versions'):
            if (new / name).is_dir():
                shutil.copytree(new / name, OLD / name)
    else:
        with zipfile.ZipFile(OLD / 'server.jar') as jar:
            digest, url, file = jar.read("META-INF/download-context").decode().strip().split("\t")
        require(Path(file).name == file and url.startswith('https://piston-data.mojang.com/'), 'Unexpected input')
        (OLD / 'cache').mkdir()
        target = OLD / 'cache' / file
        subprocess.run(['curl', '-fsSL', '--max-time', '240', '--retry', '3', url, '-o', str(target)], check=True)
        require(sha(target) == digest, 'Mojang input hash')
        subprocess.run([str(JAVA / 'java'), '-Dpaperclip.patchonly=true', '-jar', 'server.jar'],
                       cwd=OLD, timeout=200, check=True)
    plugins = OLD / 'plugins'
    (plugins / 'Slimefun').mkdir(parents=True)
    shutil.copytree(new / 'plugins/bStats', plugins / 'bStats')
    with zipfile.ZipFile(TOP / 'v83.jar') as jar:
        (OLD / MAP).write_bytes(jar.read('item-models.yml'))
    require(sha(OLD / MAP) == 'bb486ec1705b01649189323465af4e53989f31b8d6d708ab33c9a6adf10d8c4d', 'v83 model map')
    shutil.copyfile(TOP / 'v83.jar', plugins / 'Slimefun.jar')
    shutil.copyfile(TOP / HISTORICAL, plugins / 'Networks.jar')
    jars = [TOP / 'v83.jar', TOP / HISTORICAL, *sorted((OLD / 'libraries').rglob('*.jar'))]
    argfile = OLD / 'compile.args'
    argfile.write_text('-cp "' + os.pathsep.join(p.as_posix() for p in jars) + '"\n')
    classes = OLD / 'fixture-classes'
    classes.mkdir()
    subprocess.run([str(JAVA / 'javac'), '--release', '25', '-proc:none', '-encoding', 'UTF-8', '@' + str(argfile),
                    '-d', str(classes), str(HERE / 'NativeDrawerDoctorProbe.java'), str(HERE / 'OldQuantum.java')],
                   check=True)
    with zipfile.ZipFile(plugins / PROBE, 'w') as jar:
        for compiled in sorted(classes.rglob('*.class')):
            jar.write(compiled, compiled.relative_to(classes))
        with zipfile.ZipFile(new / 'plugins' / PROBE) as other:
            jar.writestr('plugin.yml', other.read('plugin.yml'))


def execute(root, java, stage):
    generation = ('v83.jar', HISTORICAL, 'paper-old.jar') if root in (OLD, RESTORED) else ('v84.jar','v71.jar','paper-new.jar')
    for key, local in zip(generation, ['plugins/Slimefun.jar', 'plugins/Networks.jar', 'server.jar']):
        require(sha(root / local) == INPUTS[key], 'Wrong input for ' + stage + ' ' + key)
    pid = run_server(root, java, stage)
    require(pid not in audit['processes'].values(), 'Reused process')
    audit['processes'][stage] = pid
    audit['probe'][stage] = sha(root / 'plugins' / PROBE)
    log = (root / (stage + '-console.log')).read_text(encoding='utf-8')
    require('All RegionFile I/O tasks to complete' in log and not any(x in log for x in
            ('Watchdog Thread','Thread failed main thread check','Error executing task on Server','NoSuchMethodError',
             'NoClassDefFoundError','Server thread dump','A single server tick took')), 'Incomplete shutdown or server fault')
    if stage not in ('repair','verify'):
        value = 70368744177666 if stage in ('admit','check') else 70368744177665
        mark = f'NATIVE_QUANTUM_UPGRADE_PASS phase={stage} stored={value} tier=14 output=17 templateMatched=true'
        require(log.count(mark)==1, 'Missing exact Quantum marker ' + stage)
        uid = re.findall(r'NATIVE_DRAWER_DOCTOR_PASS ' + stage + r' world=([0-9a-f-]{36})', log)
        require(len(uid) == 1 and (not audit['worlds'] or audit['worlds']['seed']==uid[0]), 'World changed ' + stage)
        audit['worlds'][stage] = uid[0]
        saved = (root / ('quantum-' + stage + '.bin')).read_bytes()
        reference = (root / ('reference-' + stage + '.bin')).read_bytes()
        same = compare(reference, saved)
        delta = compare((root / CANARY).read_bytes(), saved)
        require(same['typed_tree_equal_ignoring_compound_order_only'], 'Native item differs from imported reference')
        diffs = delta['typed_differences']
        require(not diffs or (BUILD=='26.4-64' and stage in ('ordinary','admit','check') and
                len(diffs)==1 and diffs[0]['path']=='$.value.entries.DataVersion.value' and
                diffs[0]['source'] < diffs[0]['imported']), 'Unexpected item drift ' + str(diffs)[:500])
        audit.setdefault('nbt', {})[stage] = delta
    current = owner.snapshot(root / DB)
    audit['ledger'][stage] = current['ledger_sha256']
    if stage == 'seed':
        audit['template'] = sha(root / CANARY)
    require(sha(root / CANARY) == audit['template'], 'Original Quantum template changed')
    print('COLD_DRAWER_PHASE', stage, pid, current['ledger_sha256'], flush=True)
    return pid


def inventory(root):
    # Hash every persistent file, including data-storage, SQLite sidecars, world IDs,
    # server settings and the plugins directory. Paper supplies its own runtime.
    return {p.relative_to(root).as_posix(): sha(p) for item in sorted(root.iterdir())
            if item.name not in ('server.jar', 'libraries', 'versions', 'cache')
            for p in ([item] if item.is_file() else sorted(item.rglob('*'))) if p.is_file()}


def check_image(root, files):
    for name, digest in files.items():
        require(sha(root / name) == digest, 'Stopped file changed: ' + name)


def transfer(root, java, stage):
    if stage != 'seed':
        return execute(root, java, stage)
    prepare_old(root)
    pid = execute(OLD, java, 'seed')
    ids = owner.read_ids(OLD / 'plugins/native-drawer-doctor-ids.properties')
    before = owner.snapshot(OLD / DB)
    owner.require_seed(before, ids)
    (OLD / 'plugins/native-drawer-doctor-wire-before.txt').write_bytes(before['templates'][ids['wire']].encode())
    execute(OLD, java, 'baseline')
    require(owner.snapshot(OLD / DB) == before, 'Old baseline changed the ledger')
    # Freeze the whole stopped server. Both restoration and upgrade come from this same image.
    files = inventory(OLD)
    require(all(k in files for k in (BLOCKS, DB, MAP, CANARY)) and any(k.startswith(NAME + '/') for k in files)
            and (OLD / BLOCKS).stat().st_size > 0, 'Incomplete Slimefun, Networks or world backup')
    audit['backup'] = {'files': len(files), 'block_storage': files[BLOCKS],
                       'manifest': hashlib.sha256(json.dumps(files, sort_keys=True).encode()).hexdigest()}
    shutil.copytree(OLD, COPY)
    check_image(COPY, files)
    plugins = root / 'plugins'
    saved_probe = TOP / 'candidate-doctor.jar'
    shutil.copyfile(plugins / PROBE, saved_probe)
    # Overlay the whole stopped image except the target's Paper runtime.
    # Verify the image before swapping only the two application jars.
    shutil.copytree(COPY, root, dirs_exist_ok=True,
                    ignore=lambda folder, _: ('server.jar', 'libraries', 'versions', 'cache')
                    if Path(folder) == COPY else ())
    check_image(root, files)
    require(owner.snapshot(root / DB) == before, 'Backup differs')
    shutil.copyfile(TOP / 'v84.jar', plugins / 'Slimefun.jar')
    shutil.copyfile(TOP / 'v71.jar', plugins / 'Networks.jar')
    print('STOPPED_IMAGE_VERIFIED', audit['backup'], flush=True)
    execute(root, java, 'ordinary')
    require(owner.snapshot(root / DB) == before, 'Unrequested migration on normal upgrade')
    with zipfile.ZipFile(TOP / 'v84.jar') as jar:
        (root / MAP).write_bytes(jar.read('item-models.yml'))
    require(sha(root / MAP) == owner.MAP_SHA256, 'Candidate map differs')
    # Emulate adding the documented option to an older configuration when absent.
    config = plugins / 'Networks/config.yml'
    data = config.read_text(encoding='utf-8')
    if not re.search(r'(?m)^\s*doctor-maintenance-only\s*:', data):
        data, count = re.subn(r'(?m)^database:[ \t]*$', 'database:\n  doctor-maintenance-only: false', data)
        require(count == 1, 'Ambiguous database settings')
        config.write_text(data, encoding='utf-8')
    shutil.copyfile(saved_probe, plugins / PROBE)
    return pid


def main():
    require(os.environ.get('GITHUB_ACTIONS') == 'true' and not sys.argv[1:], 'Disposable CI only')
    if BASELINE == 'shipped-r158':
        verify_shipped_bundle()
    for path, expected in INPUTS.items():
        require(sha(TOP / path) == expected, 'Unexpected input ' + path)
    require(not any(p.exists() for p in [OLD,CURRENT,COPY,RESTORED]), 'Fresh work directories required')
    require(owner.CORE_HEAD == '3cb1302d8965ab8142cd633b852faf8c93bfdbee', 'Different integration commit')
    sys.argv = ['probe', '--core', 'v84.jar', '--networks', 'v71.jar', '--server', 'paper-new.jar',
                '--work-dir', str(CURRENT), '--java-home', os.environ['JAVA_HOME'], '--paper-build', BUILD,
                '--core-head',owner.CORE_HEAD,'--networks-head',SOURCE,'--core-sha256',INPUTS['v84.jar'],
                '--networks-sha256',INPUTS['v71.jar']]
    # Retain the complete original Doctor proof. Substitute the public seed only.
    owner.boot = transfer
    owner.main()
    after = owner.snapshot(CURRENT / DB)
    old = owner.snapshot(OLD / DB)
    shutil.copyfile(COPY / 'plugins' / PROBE, CURRENT / 'plugins' / PROBE)
    for phase in ('admit','check'):
        execute(CURRENT, JAVA / 'java', phase)
        require(owner.snapshot(CURRENT / DB) == after, 'Drawer state changed after repair')
    files = inventory(OLD)
    require(hashlib.sha256(json.dumps(files, sort_keys=True).encode()).hexdigest()
            == audit['backup']['manifest'], 'Historical server changed')
    check_image(COPY, files)
    shutil.copytree(COPY, RESTORED)
    check_image(RESTORED, files)
    execute(RESTORED, JAVA / 'java', 'restored')
    require(owner.snapshot(RESTORED / DB) == old == owner.snapshot(OLD / DB), 'Old restore differs')
    require(len(audit['processes'])==8, 'Eight fresh processes required')
    audit.update(result='PASS', paper_target=BUILD, scope='Disposable, synthesized stock on public binaries')
    (TOP / 'upgrade.json').write_text(json.dumps(audit, indent=2))
    print('PUBLISHED_UPGRADE_RESTORE_PASS', BUILD, flush=True)


if __name__ == '__main__':
    main()
