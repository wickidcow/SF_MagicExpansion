#!/usr/bin/env python3
"""Connected native Water Cloud controls in a fresh loopback-only disposable world."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import socket
import subprocess
import sys
import time
import uuid

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / 'tests/runtime'))
from watercloud_nbt import negative_controls, verify_reload_receipts
CORE_SHA = '1be90c31dd69f42c3508e81b5575d38c57cdc12a9aa03923cf4d6774d1dc5f73'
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
    parser.add_argument('--wire-version', choices=('1.21.11', '26.1'), required=True)
    parser.add_argument('--bridge-dir', type=Path)
    parser.add_argument('--work', required=True, type=Path)
    args = parser.parse_args()
    negative_controls()
    assert sha(args.core) == CORE_SHA, 'The exact published v83 core is required'
    assert sha(args.server) == args.server_sha256
    if args.wire_version == '26.1':
        assert args.bridge_dir is not None, 'Paper 26.3 requires the explicitly pinned test-only protocol bridge'
        assert all(sha(args.bridge_dir / name) == digest for name, digest in BRIDGE_SHA.items())
    else:
        assert args.bridge_dir is None, 'The baseline client must connect directly without a bridge'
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
                    str(ROOT / 'tests/runtime/WaterCloudAlternateProbe.java')], check=True)
    (classes / 'plugin.yml').write_text("name: WaterCloudAlternateProbe\nmain: audit.WaterCloudAlternateProbe\nversion: '1'\napi-version: '1.21.11'\ndepend: [Slimefun, magicexpansion]\n")
    subprocess.run(['jar', '--create', '--file', str(plugins / 'WaterCloudAlternateProbe.jar'), '-C', str(classes), '.'], check=True)
    shutil.copyfile(args.core, plugins / 'Slimefun.jar')
    shutil.copyfile(args.addon, plugins / 'MagicExpansion.jar')
    shutil.copyfile(args.server, server / 'server.jar')
    if args.bridge_dir is not None:
        for name in BRIDGE_SHA:
            shutil.copyfile(args.bridge_dir / name, plugins / name)
    (server / 'eula.txt').write_text('eula=true\n')
    actor = 'WaterCloudProbe'
    actor_id = str(uuid.UUID(bytes=hashlib.md5(('OfflinePlayer:' + actor).encode()).digest(), version=3))
    (server / 'whitelist.json').write_text(json.dumps([{'name': actor, 'uuid': actor_id}]) + '\n')
    (server / 'ops.json').write_text('[]\n')
    with socket.socket() as port_probe:
        port_probe.bind(('127.0.0.1', 0))
        port = port_probe.getsockname()[1]
    (server / 'server.properties').write_text(
        f'online-mode=false\nserver-ip=127.0.0.1\nserver-port={port}\nenforce-secure-profile=false\n'
        'white-list=true\nenforce-whitelist=true\n'
        'level-name=watercloud-disposable\nlevel-type=minecraft:flat\n'
        'generator-settings={"layers":[{"height":1,"block":"minecraft:bedrock"}],"biome":"minecraft:plains"}\n'
        'view-distance=2\nsimulation-distance=2\nspawn-protection=0\n'
        'pause-when-empty-seconds=-1\ngenerate-structures=false\n')
    inputs = {str(path.relative_to(server)): sha(path) for path in [server / 'server.jar', *plugins.glob('*.jar')]}
    (work / 'input-sha256.json').write_text(json.dumps(inputs, indent=2) + '\n')
    sequence = 0
    all_receipts = []
    native_pids = []

    for phase in ('first', 'restart'):
        assert all(sha(server / path) == digest for path, digest in inputs.items()), 'Native input changed between boots'
        for name in ('ready.txt', 'response.json', 'control.json'):
            (evidence / name).unlink(missing_ok=True)
        console = (work / f'{phase}-server.log').open('w')
        child = subprocess.Popen(['java', '-Xms256M', '-Xmx1400M', '-XX:ActiveProcessorCount=2',
                                 '-Dterminal.jline=false', '-Dterminal.ansi=false',
                                 '-Dwatercloud.fixture=disposable', f'-Dwatercloud.evidence={evidence}',
                                 '-jar', 'server.jar', '--nogui'], cwd=server, stdin=subprocess.DEVNULL,
                                 stdout=console, stderr=subprocess.STDOUT)
        native_pids.append(child.pid)
        bot = None
        botlog = None

        def healthy():
            if (evidence / 'FAIL.txt').exists():
                raise AssertionError((evidence / 'FAIL.txt').read_text())
            if child.poll() is not None:
                raise AssertionError(f'Native server exited before required receipts: {child.returncode}')

        def until(predicate, limit=30):
            deadline = time.monotonic() + limit
            while time.monotonic() < deadline:
                healthy()
                value = predicate()
                if value:
                    return value
                time.sleep(.05)
            raise AssertionError('Native fixture timed out waiting for its exact acceptance condition')

        def command(text):
            nonlocal sequence
            sequence += 1
            temp = evidence / 'control.tmp'
            temp.write_text(json.dumps({'sequence': sequence, 'command': text}))
            temp.replace(evidence / 'control.json')

            def response():
                try:
                    data = json.loads((evidence / 'response.json').read_text())
                except (FileNotFoundError, json.JSONDecodeError):
                    return None
                return data if data.get('sequence') == sequence else None
            value = until(response, 15)
            assert value['ok'], value
            if text != 'status':
                all_receipts.append({'phase': phase, **value})
                print(text, value.get('stage'), 'PASS', flush=True)
            return value

        def action(name, **values):
            bot.stdin.write(json.dumps({'action': name, **values}) + '\n')
            bot.stdin.flush()

        def state(predicate, limit=30):
            return until(lambda: (data if predicate(data := command('status')) else None), limit)

        def cast(name):
            command('prepare ' + name)
            time.sleep(.25)
            action('use', yaw=0, pitch=12)
            return state(lambda s: s['hookAlive'] and s['water'])

        try:
            until(lambda: (evidence / 'ready.txt').exists()
                  and 'Done (' in (work / f'{phase}-server.log').read_text(), 180)
            botlog = (work / f'{phase}-client.log').open('w')
            bot = subprocess.Popen(['node', str(ROOT / 'tests/runtime/watercloud_client.cjs'), str(port),
                                    args.wire_version, str(args.client_dependencies.resolve())],
                                   stdin=subprocess.PIPE, text=True, stdout=botlog, stderr=subprocess.STDOUT)
            action('connect')
            state(lambda s: s['online'])
            time.sleep(1)
            if phase == 'first':
                for mode in ('default', 'compatibility'):
                    cast(mode)
                    command('check-untouched')

                cast('auto')
                action('look', yaw=90, pitch=12)
                state(lambda s: s['stage'] == 'FULL_BITE')
                time.sleep(.4)
                command('check-aim')
                current = command('status')
                action('look', yaw=current['yaw'], pitch=12)
                state(lambda s: s['activeCount'] == 0 and s['spawns'] == 2)
                command('check-paid')

                for mode in ('cancel-manual', 'cancel-spawn', 'alter-spawn', 'toggle-spawn', 'reload-spawn', 'reentry-spawn', 'recast-spawn'):
                    cast(mode)
                    action('use')
                    if mode == 'recast-spawn':
                        state(lambda s: s['spawns'] > 0 and s['activeCount'] == 1)
                        command('check-recast')
                    else:
                        state(lambda s: s['activeCount'] == 0)
                        command('check-paid' if mode == 'reentry-spawn' else 'check-unpaid')

                cast('quit')
                action('disconnect')
                state(lambda s: not s['online'] and s['activeCount'] == 0)
                command('check-quit')
                action('connect')
                state(lambda s: s['online'])
                command('check-rejoined')

                cast('slot')
                action('slot', slot=1)
                state(lambda s: s['activeCount'] == 0)
                command('check-unpaid')
                action('slot', slot=0)

                cast('expire-session')
                command('expire-session')
                state(lambda s: s['activeCount'] == 0)
                command('check-unpaid')

                cast('expire-full')
                action('look', yaw=90, pitch=12)
                state(lambda s: s['stage'] == 'FULL_BITE')
                command('expire-full')
                state(lambda s: s['stage'] == 'WAITING')
                command('check-full-expiry')

                cast('death')
                command('death')
                command('check-death')
                loaded_before = (work / f'{phase}-client.log').read_text().count('WATER_CLOUD_CLIENT_LOADED')
                action('respawn')
                until(lambda: (work / f'{phase}-client.log').read_text().count('WATER_CLOUD_CLIENT_LOADED') > loaded_before)
                command('check-respawned')

                current = cast('auto')
                action('look', yaw=current['yaw'], pitch=12)
                state(lambda s: s['activeCount'] == 0 and s['spawns'] == 2)
                command('check-paid')
                command('capture')
                action('use', yaw=0, pitch=12)
                state(lambda s: s['activeCount'] == 1)
                command('disable')
                command('persist')
            else:
                command('restart-check')
                time.sleep(2)
                command('restart-check')
                command('finish')
            action('stop')
            bot.wait(timeout=15)
            assert bot.returncode == 0, f'Connected client failed: {bot.returncode}'
            child.wait(timeout=45)
            assert child.returncode == 0, f'Native server failed: {child.returncode}'
            required = 'FIRST_PASS.txt' if phase == 'first' else 'PASS.txt'
            assert (evidence / required).is_file(), 'Native completion receipt missing'
        finally:
            if bot is not None and bot.poll() is None:
                bot.terminate()
                bot.wait(timeout=10)
            if child.poll() is None:
                child.terminate()
                child.wait(timeout=30)
            console.close()
            if botlog is not None:
                botlog.close()
            (work / 'receipts.json').write_text(json.dumps(all_receipts, indent=2) + '\n')
    assert native_pids[0] != native_pids[1], 'Restart must use a separate JVM'
    assert all(sha(server / path) == digest for path, digest in inputs.items())
    # Both pinned native runtimes expose 43 inventory/equipment slots. Require
    # every slot, including the two beyond the historical 41-slot layout,
    # rather than silently comparing only an older prefix.
    comparison = verify_reload_receipts(evidence, 43)
    (work / 'RESULT.json').write_text(json.dumps({'result': 'PASS', 'jvms': native_pids,
        'core_sha256': CORE_SHA, 'addon_sha256': sha(args.addon), 'server_sha256': args.server_sha256,
        'wire_version': args.wire_version, 'receipts': len(all_receipts),
        'test_only_protocol_bridge': BRIDGE_SHA if args.bridge_dir is not None else {},
        'independent_native_data_comparison': comparison}, indent=2) + '\n')
    print('WATER_CLOUD_CONNECTED_NATIVE_PASS', work, flush=True)


if __name__ == '__main__':
    run()
