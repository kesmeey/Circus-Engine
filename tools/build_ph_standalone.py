"""Package the reviewed PH localization as one directly-readable game APK.

Use an immutable, already-verified runtime APK and an asset preparation receipt.
Original game files are read only; every new artifact belongs to --output.
"""
import argparse
import datetime
import hashlib
import json
import os
from pathlib import Path
import subprocess
import sys
import xml.etree.ElementTree as ET
import zipfile
from extract_pe_icon import extract_icon

ROOT = Path(__file__).resolve().parent.parent
ANDROID = '{http://schemas.android.com/apk/res/android}'
PACKAGE = 'org.circus.dc4ph.cn'
LIMIT = (1 << 32) - 1

def sha(path):
    digest = hashlib.sha256()
    with Path(path).open('rb') as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b''):
            digest.update(block)
    return digest.hexdigest()

def run(arguments, output, name):
    env = os.environ.copy()
    env.update(TEMP=str(output/'tmp'), TMP=str(output/'tmp'), TMPDIR=str(output/'tmp'))
    with (output/(name+'.log')).open('wb') as log:
        result = subprocess.run([str(arg) for arg in arguments], env=env, stdout=log, stderr=subprocess.STDOUT)
    if result.returncode:
        raise RuntimeError(name+' failed; see '+str(output/(name+'.log')))

def main():
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument('--runtime-apk', type=Path, required=True)
    cli.add_argument('--assets', type=Path, required=True)
    cli.add_argument('--output', type=Path, required=True)
    cli.add_argument('--source-root', type=Path, default=ROOT)
    cli.add_argument('--sdk', type=Path, required=True)
    cli.add_argument('--java-home', type=Path, required=True)
    cli.add_argument('--signing-key', type=Path, required=True)
    args = cli.parse_args()
    out = args.output.resolve()
    if out.exists():
        raise SystemExit('Use a new output directory; previous packages are retained')
    out.mkdir(parents=True)
    (out/'tmp').mkdir()
    prepared = json.loads(args.assets.read_text(encoding='utf-8'))
    entries = []
    seen = set()
    for number, item in enumerate(prepared['files']):
        logical = item['path'].replace('\\', '/')
        if logical.startswith('/') or ':' in logical or any(part in ('', '.', '..') for part in logical.split('/')) or logical.lower() in seen:
            raise RuntimeError('Unsafe or duplicate game path: '+logical)
        seen.add(logical.lower())
        source = Path(item['source']).resolve(strict=True)
        size = source.stat().st_size
        if size != item['length'] or size > LIMIT:
            raise RuntimeError('Asset size changed or exceeds ZIP32: '+logical)
        entry = {'path': logical, 'asset': 'bundled/data/%06d.bin' % number, 'length': size, 'sha256': item['sha256']}
        if 'image' in item:
            entry['image'] = item['image']
        entries.append((entry, source))
    if not {'advdata/mes/start.mes', 'lanlan.ttf', 'uif_config.json', 'dc4phdl.exe'}.issubset(seen):
        raise RuntimeError('Required reviewed edition resources are absent')
    estimated = sum(entry['length'] for entry, _ in entries) + args.runtime_apk.stat().st_size + 16 * 1024 * 1024
    if estimated >= LIMIT or len(entries) + 2000 >= 65535:
        raise RuntimeError('Prepared game cannot fit one ZIP32 APK; further asset conversion is needed')

    ET.register_namespace('android', ANDROID[1:-1])
    root = ET.parse(args.source_root/'runtime/android/AndroidManifest.xml').getroot()
    original = root.attrib['package']
    root.set('package', PACKAGE)
    version_code=int(root.get(ANDROID+'versionCode'))
    version=root.get(ANDROID+'versionName')
    if version_code<48 or not version:
        raise RuntimeError('Standalone version must come from a reviewed runtime manifest')
    app = root.find('application')
    app.set(ANDROID+'label', 'D.C.4 Plus Harmony')
    icon_source=next(source for entry,source in entries if entry['path'].lower()=='dc4phdl.exe')
    icon_resources=out/'game-icon-res'
    icon=extract_icon(icon_source,icon_resources/'drawable-nodpi/ph_game_icon.png')
    (out/'game-icon.json').write_text(json.dumps(icon,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
    app.set(ANDROID+'icon','@drawable/ph_game_icon')
    app.set(ANDROID+'roundIcon','@drawable/ph_game_icon')
    ET.SubElement(app, 'meta-data', {ANDROID+'name': 'circus.bundled_game', ANDROID+'value': 'true'})
    for node in root.iter():
        name = node.get(ANDROID+'name')
        if name and name.startswith('.'):
            node.set(ANDROID+'name', original+name)
        if node.tag == 'provider':
            node.set(ANDROID+'authorities', node.get(ANDROID+'authorities').replace(original, PACKAGE))
        if node.tag == 'instrumentation':
            node.set(ANDROID+'targetPackage', PACKAGE)
    for activity in app.findall('activity'):
        for intent in list(activity.findall('intent-filter')):
            if any(action.get(ANDROID+'name') == 'android.intent.action.MAIN' for action in intent.findall('action')):
                activity.remove(intent)
        if activity.get(ANDROID+'name') == original+'.LauncherActivity':
            activity.set(ANDROID+'exported', 'false')
        if activity.get(ANDROID+'name') == original+'.RuntimeActivity':
            activity.set(ANDROID+'exported', 'true')
            intent = ET.SubElement(activity, 'intent-filter')
            ET.SubElement(intent, 'action', {ANDROID+'name': 'android.intent.action.MAIN'})
            ET.SubElement(intent, 'category', {ANDROID+'name': 'android.intent.category.LAUNCHER'})
    manifest = out/'AndroidManifest.xml'
    ET.ElementTree(root).write(manifest, encoding='utf-8', xml_declaration=True)
    index = {'schema': 1, 'profile': 'dc4ph-abb6', 'executable': 'DC4PHDL.exe', 'files': [entry for entry, _ in entries]}
    index_bytes = (json.dumps(index, ensure_ascii=False, separators=(',', ':'))+'\n').encode('utf-8')
    (out/'index.json').write_bytes(index_bytes)
    bt = args.sdk/'build-tools/36.0.0'
    java = args.java_home/'bin/java.exe'
    resource_apk = out/'resources.apk'
    run([bt/'aapt.exe', 'package', '-f', '-M', manifest, '-S', icon_resources, '-S', args.source_root/'runtime/android/res', '-I', args.sdk/'platforms/android-36/android.jar', '-A', args.source_root/'runtime/android/assets', '-F', resource_apk], out, 'resources')
    unsigned = out/'unsigned.apk'
    # Python conservatively defaults to 2GiB, while ZIP32 unsigned offsets
    # cover 4GiB. No individual entry or central-directory offset exceeds u32.
    zipfile.ZIP64_LIMIT = LIMIT
    with zipfile.ZipFile(unsigned, 'w', allowZip64=False) as target:
        for archive_path, resources_only in [(resource_apk, True), (args.runtime_apk, False)]:
            with zipfile.ZipFile(archive_path) as source_zip:
                for old in source_zip.infolist():
                    name = old.filename
                    if not resources_only and (name in ('AndroidManifest.xml', 'resources.arsc') or name.startswith(('res/', 'assets/', 'META-INF/'))):
                        continue
                    info = zipfile.ZipInfo(name, (1980, 1, 1, 0, 0, 0))
                    info.compress_type = old.compress_type
                    with source_zip.open(old) as source, target.open(info, 'w') as dest:
                        for block in iter(lambda: source.read(1024*1024), b''):
                            dest.write(block)
        target.writestr('assets/bundled/index.json', index_bytes, compress_type=zipfile.ZIP_STORED)
        for number, (entry, path) in enumerate(entries):
            info = zipfile.ZipInfo('assets/'+entry['asset'], (1980, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_STORED
            info.file_size = entry['length']
            digest = hashlib.sha256()
            with path.open('rb') as source, target.open(info, 'w', force_zip64=False) as dest:
                for block in iter(lambda: source.read(1024*1024), b''):
                    digest.update(block)
                    dest.write(block)
            if digest.hexdigest() != entry['sha256']:
                raise RuntimeError('Source bytes changed while packaging '+entry['path'])
            if number % 100 == 0:
                print('Packed', number, '/', len(entries), flush=True)
    aligned = out/'aligned.apk'
    run([bt/'zipalign.exe', '-f', '4', unsigned, aligned], out, 'align')
    apk = out/('DC4PH-cn-standalone-'+version.split('-')[0]+'.apk')
    signer = [java, '-Xmx1024m', '-jar', bt/'lib/apksigner.jar']
    run([*signer, 'sign', '--ks', args.signing_key, '--ks-pass', 'pass:android', '--key-pass', 'pass:android', '--min-sdk-version', '26', '--v1-signing-enabled', 'false', '--v2-signing-enabled', 'true', '--v3-signing-enabled', 'true', '--v4-signing-enabled', 'false', '--out', apk, aligned], out, 'sign')
    run([*signer, 'verify', '--verbose', '--print-certs', apk], out, 'verify')
    run([bt/'aapt.exe', 'dump', 'badging', apk], out, 'badging')
    with zipfile.ZipFile(apk) as package:
        for entry, _ in entries:
            info = package.getinfo('assets/'+entry['asset'])
            if info.compress_type != zipfile.ZIP_STORED or info.file_size != entry['length'] or info.extract_version >= 45:
                raise RuntimeError('Game assets must be directly readable ZIP32 STORED entries')
    result = {'schema': 1, 'package': PACKAGE, 'version': version, 'version_code': version_code, 'created_utc': datetime.datetime.now(datetime.timezone.utc).isoformat(), 'apk': str(apk), 'bytes': apk.stat().st_size, 'sha256': sha(apk), 'base_runtime_apk': str(args.runtime_apk), 'base_runtime_sha256': sha(args.runtime_apk), 'asset_preparation': str(args.assets), 'asset_preparation_sha256': sha(args.assets), 'index_sha256': hashlib.sha256(index_bytes).hexdigest(), 'files': len(entries), 'asset_bytes': sum(entry['length'] for entry, _ in entries), 'converted_images': sum('image' in entry for entry, _ in entries), 'game_assets_included': True, 'game_or_font_added_to_Git': False, 'assets_stored_without_first_launch_extraction': True, 'original_game_executed_or_written': False, 'runtime_source_root': str(args.source_root), 'game_EXE_icon': icon}
    (out/'package-report.json').write_text(json.dumps(result, ensure_ascii=False, indent=2)+'\n', encoding='utf-8')
    print(json.dumps(result, ensure_ascii=False), flush=True)

if __name__ == '__main__':
    main()
