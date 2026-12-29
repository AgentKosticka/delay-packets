#!/usr/bin/env python3
"""Launch the production Delay Packets jar with its separate probe on a fresh Linux client.

Uses official launcher metadata and pinned dependencies from versions.csv. Audio assets
are intentionally omitted. This is a local integrated-world smoke test, not multiplayer.
"""
import argparse
import concurrent.futures
import csv
import hashlib
import json
import os
import re
import shutil
import subprocess
import tempfile
import time
import urllib.parse
import urllib.request
import zipfile
from pathlib import Path


MANIFEST = 'https://piston-meta.mojang.com/mc/game/version_manifest_v2.json'
FABRIC_META = 'https://meta.fabricmc.net/v2/versions/loader/'


def fetch(url, path, sha1=None, size=None):
    path.parent.mkdir(parents=True, exist_ok=True)
    for attempt in range(3):
        try:
            request = urllib.request.Request(url, headers={'User-Agent': 'DelayPacketsSmoke/1.0'})
            with urllib.request.urlopen(request, timeout=60) as response:
                with path.open('wb') as out:
                    shutil.copyfileobj(response, out)
            if size is not None and path.stat().st_size != size:
                raise ValueError(f'wrong length: {url}')
            if sha1 and hashlib.sha1(path.read_bytes()).hexdigest() != sha1:
                raise ValueError(f'SHA1 mismatch: {url}')
            return path
        except (OSError, ValueError):
            path.unlink(missing_ok=True)
            if attempt == 2:
                raise
            time.sleep(2**attempt)


def descriptor(spec, path):
    return fetch(spec['url'], path, spec.get('sha1'), spec.get('size'))


def load_json(path):
    return json.loads(path.read_text(encoding='utf-8'))


def allows(rules):
    if rules is None:
        return True
    allowed = False
    for rule in rules:
        operating = rule.get('os', {})
        if operating.get('name', 'linux') != 'linux':
            continue
        if operating.get('arch', 'x86_64') not in ('x86_64', 'amd64'):
            continue
        if 'version' in operating or 'versionRange' in operating:
            # Refuse to guess how to apply a new Linux-specific version rule.
            raise ValueError(f'unsupported Linux release rule: {rule}')
        if any(rule.get('features', {}).values()):
            continue
        allowed = rule['action'] == 'allow'
    return allowed


def maven_path(coord):
    group, artifact, version, *classifier = coord.split(':')
    if classifier:
        suffix = '-' + classifier[0]
    else:
        suffix = ''
    filename = f'{artifact}-{version}{suffix}.jar'
    return '/'.join((group.replace('.', '/'), artifact, version, filename))


def libkey(library):
    group, artifact, _, *classifier = library['name'].split(':')
    return group, artifact, tuple(classifier)


def library_jobs(game, fabric, root):
    # Fabric overrides Mojang's versions of any shared libraries.
    libraries = {libkey(lib): lib for lib in game['libraries'] + fabric['libraries']}
    jobs = []
    classpath = []
    old_natives = []
    for lib in libraries.values():
        if not allows(lib.get('rules')):
            continue
        path = maven_path(lib['name'])
        artifact = lib.get('downloads', {}).get('artifact')
        if artifact is None and 'downloads' not in lib:
            artifact = {'url': lib['url'] + urllib.parse.quote(path, safe='/'), 'sha1': lib.get('sha1'), 'size': lib.get('size')}
        if artifact:
            dest = root / 'libraries' / artifact.get('path', path)
            jobs.append((artifact, dest))
            classpath.append(dest)
        if lib.get('natives', {}).get('linux'):
            key = lib['natives']['linux'].replace('${arch}', '64')
            spec = lib['downloads']['classifiers'][key]
            dest = root / 'libraries' / spec['path']
            jobs.append((spec, dest))
            old_natives.append(dest)
    return jobs, classpath, old_natives


def download_jobs(jobs):
    with concurrent.futures.ThreadPoolExecutor(max_workers=10) as pool:
        list(pool.map(lambda job: descriptor(*job), jobs))


def permitted_asset(name):
    # Allow only known non-audio resource types, including Minecraft's font archives.
    parts = name.lower().split('/')
    if any(part in ('audio', 'sounds', 'sound', 'music') for part in parts):
        return False
    suffix = Path(name).suffix.lower()
    return suffix in ('.json', '.png', '.icns', '.mcmeta') or (
        'font' in parts and suffix == '.zip')


def asset_setup(game, root):
    spec = game['assetIndex']
    index_path = root / 'assets' / 'indexes' / (spec['id'] + '.json')
    index = load_json(descriptor(spec, index_path))
    retained = {name: obj for name, obj in index['objects'].items() if permitted_asset(name)}
    retained_hashes = {obj['hash']: obj for obj in retained.values()}
    jobs = []
    for sha1, obj in retained_hashes.items():
        if not re.fullmatch('[a-f0-9]{40}', sha1):
            raise ValueError('invalid asset hash')
        path = f'{sha1[:2]}/{sha1}'
        jobs.append(({'url': f'https://resources.download.minecraft.net/{path}', 'sha1': sha1,
                      'size': obj['size']}, root / 'assets' / 'objects' / path))
    print(f'Downloading {len(jobs)} non-audio assets; omitted {len(index["objects"]) - len(retained)} other entries', flush=True)
    download_jobs(jobs)
    # Keep omitted assets out of the launcher's resource index entirely.
    index['objects'] = retained
    index_path.write_text(json.dumps(index), encoding='utf-8')


def substitute(args, values):
    result = []
    for item in args:
        if isinstance(item, dict):
            if not allows(item.get('rules')):
                continue
            item = item['value']
        for arg in item if isinstance(item, list) else [item]:
            result.append(re.sub(r'\$\{([^}]+)\}', lambda match: str(values[match[1]]), arg))
    return result


def mod_file(root, coordinate, base):
    path = maven_path(coordinate)
    return fetch(base + urllib.parse.quote(path, safe='/'), root / 'game' / 'mods' / Path(path).name)


def jar_metadata(path):
    with zipfile.ZipFile(path) as jar:
        return json.loads(jar.read('fabric.mod.json'))


def write_test_options(game, data_version):
    if type(data_version) is not int or data_version <= 0:
        raise ValueError('invalid Minecraft data version')
    options = (f'version:{data_version}\n'
               'onboardAccessibility:false\n'
               'tutorialStep:none\n'
               'soundCategory_master:0.0\n'
               'renderDistance:2\nsimulationDistance:5\nmaxFps:60\nenableVsync:false\n')
    (game / 'options.txt').write_text(options, encoding='utf-8')


def timeout_diagnostics(proc, java, log, game):
    # Inspect the test JVM while still alive: screen methods may be visible on
    # the render thread, and loader/auth/world stalls are distinguishable.
    jcmd = str(Path(java).with_name('jcmd'))
    try:
        threads = subprocess.run([jcmd, str(proc.pid), 'Thread.print'], cwd=game,
                                 capture_output=True, text=True, timeout=15, check=False)
        print('Timed-out test JVM thread dump (first 20000 characters):', flush=True)
        print((threads.stdout + threads.stderr)[:20000], flush=True)
    except (OSError, subprocess.TimeoutExpired) as exc:
        print(f'Could not obtain test JVM thread dump: {exc}', flush=True)
    if log.is_file():
        print(log.read_text(errors='replace')[-25000:], flush=True)


def run(args, root):
    with args.versions.open(newline='') as source:
        rows = [row for row in csv.DictReader(source) if row['minecraft'] == args.minecraft]
    if len(rows) != 1:
        raise ValueError('Minecraft version must occur exactly once in versions.csv')
    row = rows[0]
    release = jar_metadata(args.jar)
    probe = jar_metadata(args.probe)
    if release['id'] != 'packet-delay' or release['depends']['minecraft'] != args.minecraft or probe['id'] != 'delay-probe':
        raise ValueError('expected exact-version production mod and separate probe')
    if not os.environ.get('DISPLAY') and not os.environ.get('WAYLAND_DISPLAY'):
        raise RuntimeError('run within xvfb-run (requires a graphics display)')
    game = root / 'game'
    mods = game / 'mods'
    mods.mkdir(parents=True)
    shutil.copyfile(args.jar, mods / 'delay-packets.jar')
    shutil.copyfile(args.probe, mods / 'delay-probe.jar')

    manifest = load_json(fetch(MANIFEST, root / 'manifest.json'))
    versions = [v for v in manifest['versions'] if v['id'] == args.minecraft and v['type'] == 'release']
    if len(versions) != 1:
        raise ValueError('expected an official stable Minecraft release')
    meta = load_json(descriptor(versions[0], root / 'minecraft.json'))
    if meta['id'] != args.minecraft or meta['javaVersion']['majorVersion'] != int(row['java']):
        raise ValueError('wrong official Minecraft version or Java version for the selected row')
    fabric = load_json(fetch(f'{FABRIC_META}{args.minecraft}/{args.loader}/profile/json', root / 'fabric.json'))
    if fabric['inheritsFrom'] != args.minecraft or fabric['id'] != f'fabric-loader-{args.loader}-{args.minecraft}':
        raise ValueError('wrong Fabric profile')
    print(f'Preparing {args.minecraft} / Loader {args.loader}', flush=True)
    client = root / f'{args.minecraft}.jar'
    natives = root / 'natives'
    java_natives = natives / 'java'
    java_natives.mkdir(parents=True)
    jobs, classpath, old_natives = library_jobs(meta, fabric, root)
    jobs.append((meta['downloads']['client'], client))
    download_jobs(jobs)
    for jar_path in old_natives:
        with zipfile.ZipFile(jar_path) as jar:
            for entry in jar.infolist():
                if not entry.is_dir() and entry.filename.endswith('.so'):
                    (java_natives / Path(entry.filename).name).write_bytes(jar.read(entry))
    classpath.append(client)
    # Use this exact client data version so option migrations do not reinterpret
    # the fresh test settings as an ancient options file. Skip interactive
    # accessibility onboarding only in this disposable test instance.
    with zipfile.ZipFile(client) as jar:
        data_version = json.loads(jar.read('version.json'))['world_version']
    write_test_options(game, data_version)
    mod_file(root, f'net.fabricmc.fabric-api:fabric-api:{row["fabricApi"]}', 'https://maven.fabricmc.net/')
    mod_file(root, f'com.terraformersmc:modmenu:{row["modMenu"]}', 'https://maven.terraformersmc.com/releases/')
    mod_file(root, f'me.shedaniel.cloth:cloth-config-fabric:{row["cloth"]}', 'https://maven.shedaniel.me/')
    asset_setup(meta, root)

    values = {'natives_directory': natives, 'launcher_name': 'DelayPacketsSmoke', 'launcher_version': '1.0',
              'classpath': os.pathsep.join(map(str, classpath)), 'auth_player_name': 'DelayProbe',
              'version_name': fabric['id'], 'game_directory': game, 'assets_root': root / 'assets',
              'assets_index_name': meta['assetIndex']['id'], 'auth_uuid': '00000000000040008000000000000001',
              'auth_access_token': '0', 'clientid': '', 'auth_xuid': '', 'user_type': 'legacy',
              'version_type': 'release', 'user_properties': '{}', 'classpath_separator': os.pathsep,
              'library_directory': root / 'libraries'}
    java = os.path.join(os.environ['JAVA_HOME'], 'bin', 'java') if os.environ.get('JAVA_HOME') else 'java'
    jvm = substitute(fabric['arguments']['jvm'] + meta['arguments']['jvm'], values)
    # Hosted Linux has no hardware GPU. Use Minecraft's real Vulkan renderer on Mesa's CPU device.
    command = [java, '-Xmx2G', '-Djava.awt.headless=true', '-Drenderpearl.vulkan.allowcpudevice=true',
               *jvm, fabric['mainClass'],
               *substitute(meta['arguments']['game'] + fabric['arguments']['game'], values)]
    env = os.environ.copy()
    env.update(LIBGL_ALWAYS_SOFTWARE='1', SDL_VIDEO_DRIVER='x11', SDL_AUDIO_DRIVER='dummy', ALSOFT_DRIVERS='null')
    print('Launching isolated packaged client and probe', flush=True)
    log = root / 'client.log'
    with log.open('wb') as out:
        with subprocess.Popen(command, cwd=game, env=env, stdout=out, stderr=subprocess.STDOUT) as proc:
            try:
                proc.wait(timeout=args.timeout)
            except subprocess.TimeoutExpired:
                try:
                    timeout_diagnostics(proc, java, log, game)
                finally:
                    proc.kill()
                    proc.wait()
                raise RuntimeError('packaged-client smoke test timed out') from None
    contents = log.read_text(errors='replace')
    print(contents[-25000:], flush=True)
    if proc.returncode != 0 or 'DELAY CLIENT PASS:' not in contents or 'DELAY MENU PASS' not in contents:
        raise RuntimeError(f'packaged-client smoke test failed (exit {proc.returncode})')
    print('Packaged-client smoke test passed, including optional settings screen.', flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--minecraft', required=True)
    parser.add_argument('--jar', required=True, type=Path)
    parser.add_argument('--probe', required=True, type=Path)
    parser.add_argument('--versions', default=Path('versions.csv'), type=Path)
    parser.add_argument('--loader', default='0.20.1')
    parser.add_argument('--timeout', type=int, default=360)
    parser.add_argument('--work-dir', type=Path, help='optional NEW directory to preserve logs and client')
    args = parser.parse_args()
    if args.work_dir:
        args.work_dir.mkdir(parents=True, exist_ok=False)
        run(args, args.work_dir.resolve())
    else:
        with tempfile.TemporaryDirectory(prefix='delay-smoke-') as name:
            run(args, Path(name))


if __name__ == '__main__':
    main()
