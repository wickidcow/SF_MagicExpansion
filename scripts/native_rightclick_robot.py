#!/usr/bin/env python3
"""Disposable connected-player Right Click Robot admission controls; no production server access."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import socket
import subprocess
import time
import uuid

ROOT = Path(__file__).resolve().parents[1]
CORE_SHA = '1be90c31dd69f42c3508e81b5575d38c57cdc12a9aa03923cf4d6774d1dc5f73'
BASELINE_ADDON_SHA = '5341b88dd51041dc279a5c69fcd3e5dab084e11f069e46254451ea4864bdea52'
BRIDGE_SHA = {
    'ViaVersion-5.12.3.jar': 'f7ee2e4f5bc9fd3fa93f4f5ae7e8a2292eb8adf8a0fbdbffbf880833bb4d7259',
    'ViaBackwards-5.12.3.jar': '181f3aadbd172ddc1819e2114d0c2aeccc640f2f1adf6d92144bfbedf1a96e83',
}


def sha(path):
    return hashlib.sha256(Path(path).read_bytes()).hexdigest()


def run():
    parser = argparse.ArgumentParser()
    parser.add_argument('--core', required=True, type=Path)
    parser.add_argument('--addon', required=True, type=Path)
    parser.add_argument('--server', required=True, type=Path)
    parser.add_argument('--server-sha256', required=True)
    parser.add_argument('--classpath', required=True, type=Path)
    parser.add_argument('--client-dependencies', required=True, type=Path)
    parser.add_argument('--wire-version', choices=('1.21.11', '26.1'), default='1.21.11')
    parser.add_argument('--bridge-dir', type=Path)
    parser.add_argument('--work', required=True, type=Path)
    parser.add_argument('--corrected', action='store_true')
    parser.add_argument('--diagnose-core-error', action='store_true')
    parser.add_argument('--runtime-cache-template', type=Path)
    args = parser.parse_args()
    assert sha(args.core) == CORE_SHA, 'Exact published v83 core required'
    assert sha(args.server) == args.server_sha256
    if not args.corrected:
        assert sha(args.addon) == BASELINE_ADDON_SHA, 'Original defect witness requires the immutable official1.1.23 JAR'
    if args.wire_version == '26.1':
        assert args.bridge_dir is not None, 'Current native Paper uses the explicitly pinned test-only bridge'
        assert all(sha(args.bridge_dir / name) == digest for name, digest in BRIDGE_SHA.items())
    else:
        assert args.bridge_dir is None, 'The baseline client must connect directly'
    args.work.mkdir(parents=True, exist_ok=False)
    work = args.work.resolve()
    server = work / 'server'
    plugins = server / 'plugins'
    plugins.mkdir(parents=True)
    evidence = work / 'evidence'
    evidence.mkdir()
    classes = work / 'probe-classes'
    classes.mkdir()
    cp = str(args.addon.resolve()) + os.pathsep + args.classpath.read_text().strip()
    subprocess.run(['javac', '--release', '21', '-cp', cp, '-d', str(classes),
                    str(ROOT / 'tests/runtime/RightClickRobotProbe.java')], check=True)
    (classes / 'plugin.yml').write_text("name: RightClickRobotProbe\nmain: audit.RightClickRobotProbe\nversion: '1'\napi-version: '1.21.11'\ndepend: [Slimefun, magicexpansion]\n")
    subprocess.run(['jar', '--create', '--file', str(plugins / 'RightClickRobotProbe.jar'), '-C', str(classes), '.'], check=True)
    shutil.copyfile(args.core, plugins / 'Slimefun.jar')
    shutil.copyfile(args.addon, plugins / 'MagicExpansion.jar')
    shutil.copyfile(args.server, server / 'server.jar')
    if args.bridge_dir is not None:
        for name in BRIDGE_SHA:
            shutil.copyfile(args.bridge_dir / name, plugins / name)
    if args.runtime_cache_template is not None:
        # A completed exact-server extraction cache can be read as a template.
        # Its worlds, databases, logs, receipts, JARs and caches remain untouched.
        assert sha(args.runtime_cache_template / 'server.jar') == args.server_sha256
        reused = {}
        for name in ('cache', 'libraries', 'versions'):
            directory = args.runtime_cache_template / name
            if directory.is_dir():
                reused.update({str(path.relative_to(args.runtime_cache_template)): sha(path)
                               for path in directory.rglob('*') if path.is_file()})
                shutil.copytree(directory, server / name)
        assert all(sha(server / path) == digest for path, digest in reused.items())
        (work / 'reused-runtime-sha256.json').write_text(json.dumps(reused, indent=2) + '\n')
    (server / 'eula.txt').write_text('eula=true\n')
    actor = 'WaterCloudProbe'
    actor_id = str(uuid.UUID(bytes=hashlib.md5(('OfflinePlayer:' + actor).encode()).digest(), version=3))
    (server / 'whitelist.json').write_text(json.dumps([{'name': actor, 'uuid': actor_id}]) + '\n')
    (server / 'ops.json').write_text('[]\n')
    with socket.socket() as probe:
        probe.bind(('127.0.0.1', 0))
        port = probe.getsockname()[1]
    (server / 'server.properties').write_text(
        f'online-mode=false\nserver-ip=127.0.0.1\nserver-port={port}\nenforce-secure-profile=false\n'
        'white-list=true\nenforce-whitelist=true\nlevel-name=robot-disposable\nlevel-type=minecraft:flat\n'
        'generator-settings={"layers":[{"height":1,"block":"minecraft:bedrock"}],"biome":"minecraft:plains"}\n'
        'view-distance=2\nsimulation-distance=2\nspawn-protection=0\npause-when-empty-seconds=-1\ngenerate-structures=false\n')
    inputs = {str(path.relative_to(server)): sha(path) for path in [server / 'server.jar', *plugins.glob('*.jar')]}
    (work / 'input-sha256.json').write_text(json.dumps(inputs, indent=2) + '\n')
    console = (work / 'server.log').open('w')
    child = subprocess.Popen(['java', '-Xms256M', '-Xmx1200M', '-XX:ActiveProcessorCount=2',
                             '-Dterminal.jline=false', '-Dterminal.ansi=false', '-Drobot.fixture=disposable',
                             f'-Drobot.evidence={evidence}', f'-Drobot.corrected={str(args.corrected).lower()}',
                             '-jar', 'server.jar', '--nogui'], cwd=server, stdin=subprocess.DEVNULL,
                             stdout=console, stderr=subprocess.STDOUT)
    bot = None
    botlog = None
    sequence = 0
    controls = []

    def until(predicate, limit=30):
        deadline = time.monotonic() + limit
        while time.monotonic() < deadline:
            if (evidence / 'FAIL.txt').exists():
                raise AssertionError((evidence / 'FAIL.txt').read_text())
            if child.poll() is not None:
                raise AssertionError(f'Native server exited before complete proof: {child.returncode}')
            result = predicate()
            if result:
                return result
            time.sleep(.05)
        raise AssertionError('Native fixture timed out before required acceptance')

    def command(text):
        nonlocal sequence
        sequence += 1
        temp = evidence / 'control.tmp'
        temp.write_text(json.dumps({'sequence': sequence, 'command': text}))
        temp.replace(evidence / 'control.json')

        def response():
            try:
                value = json.loads((evidence / 'response.json').read_text())
            except (FileNotFoundError, json.JSONDecodeError):
                return None
            return value if value.get('sequence') == sequence else None
        result = until(response, 15)
        assert result['ok'], result
        if text != 'status':
            controls.append(result)
            print(text, 'PASS', {key: result.get(key) for key in ('events', 'sourceChecks', 'actualFurnaceMenuOpened')}, flush=True)
        return result

    def action(name):
        bot.stdin.write(json.dumps({'action': name}) + '\n')
        bot.stdin.flush()

    try:
        until(lambda: (evidence / 'ready.txt').exists() and 'Done (' in (work / 'server.log').read_text(), 180)
        botlog = (work / 'client.log').open('w')
        bot = subprocess.Popen(['node', str(ROOT / 'tests/runtime/watercloud_client.cjs'), str(port),
                                args.wire_version, str(args.client_dependencies.resolve())], stdin=subprocess.PIPE,
                               text=True, stdout=botlog, stderr=subprocess.STDOUT)
        action('connect')
        def ready():
            status = command('status')
            return status.get('profile') and status.get('menusReady') and (
                'WATER_CLOUD_CLIENT_LOADED' in (work / 'client.log').read_text())
        until(ready)
        time.sleep(.5)
        for scenario in ('all-off', 'allow', 'all-six', 'deny-target', 'cancel-lowest', 'deny-source', 'revoke-source', 'move-away', 'gui-allow', 'gui-revoke'):
            command('check ' + scenario)
        if args.diagnose_core_error:
            command('check core-error')
        action('stop')
        assert bot.wait(timeout=15) == 0, 'Connected client failed'
        command('finish')
        assert child.wait(timeout=90) == 0, 'Native server did not exit cleanly'
        assert (evidence / 'PASS.txt').exists() and not (evidence / 'FAIL.txt').exists()
        assert all(sha(server / path) == digest for path, digest in inputs.items()), 'Native input changed'
        receipts = json.loads((evidence / 'receipts.json').read_text())
        assert len(receipts) == 10 + int(args.diagnose_core_error)
        assert all(x['before'] == x['after'] and x['nativeSlots'] >= 41 for x in receipts)
        result = {'complete': True, 'corrected': args.corrected, 'nativePid': child.pid,
                  'wireVersion': args.wire_version, 'bridge': args.bridge_dir is not None,
                  'kind': 'corrected-robot-admission' if args.corrected else 'original-regression-witness',
                  'testSources': {str(path.relative_to(ROOT)): sha(path) for path in
                                  (ROOT / 'tests/runtime/RightClickRobotProbe.java', Path(__file__).resolve(),
                                   ROOT / 'tests/runtime/watercloud_client.cjs')},
                  'java': subprocess.run(['java', '-version'], capture_output=True, text=True, check=True).stderr,
                  'controls': controls, 'inputs': inputs, 'receipts': receipts}
        (work / 'result.json').write_text(json.dumps(result, indent=2) + '\n')
        print('RIGHT_CLICK_ROBOT_COMPLETE', len(receipts), flush=True)
    finally:
        if bot is not None and bot.poll() is None:
            bot.terminate()
            bot.wait(timeout=15)
        if child.poll() is None:
            if (evidence / 'FAIL.txt').exists():
                try:
                    child.wait(timeout=20)
                except subprocess.TimeoutExpired:
                    pass
            if child.poll() is None:
                child.terminate()
                try:
                    child.wait(timeout=20)
                except subprocess.TimeoutExpired:
                    child.kill()
                    child.wait(timeout=10)
        (work / 'process-exit.json').write_text(json.dumps({'pid': child.pid, 'exitCode': child.returncode}) + '\n')
        console.close()
        if botlog is not None:
            botlog.close()


if __name__ == '__main__':
    run()
