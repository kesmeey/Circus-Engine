"""Prepare a known PH game's Android assets without copying unchanged resources.

Only opaque, non-colorkey loose BG images may become same-size JPEGs. Native
scripts, containers, characters, UI and user game files remain unmodified.
Outputs include the portable APK asset index and a private source-file manifest
for a packager to stream originals/changed JPEGs directly into ZIP_STORED entries.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import struct
import subprocess
import tempfile

from build_desktop import ROOT, build, build_environment


def digest(path):
    checksum = hashlib.sha256()
    with path.open('rb') as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b''):
            checksum.update(block)
    return checksum.hexdigest()


def runtime_inputs(game):
    result = []
    for path in (game / 'Advdata').rglob('*'):
        if not path.is_file():
            continue
        relative = path.relative_to(game)
        if any(part.lower() == '.dav' for part in relative.parts):
            continue
        if relative.parts[1].lower() == 'savedata':
            continue
        result.append(path)
    result += [game / name for name in ('DC4PHDL.exe', 'lanlan.ttf', 'uif_config.json')]
    return sorted(result, key=lambda path: path.relative_to(game).as_posix().lower())


def movie_probe(ffmpeg, path):
    run = subprocess.run([str(ffmpeg), '-hide_banner', '-i', str(path)], stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    text = run.stdout.decode('utf-8', 'replace')
    duration = re.search(r'Duration: (\d+):(\d+):([\d.]+)', text)
    geometry = re.search(r'Video:.*?\b(\d{2,5})x(\d{2,5})\b', text)
    fps = re.search(r'Video:.*?([\d.]+) fps', text)
    audio = re.search(r'Audio: ([^,]+), (\d+) Hz, ([^,\r\n]+)', text)
    if not all((duration, geometry, fps, audio)):
        raise RuntimeError('Unable to inspect video/audio streams: ' + str(path))
    return {'duration_seconds': int(duration[1])*3600+int(duration[2])*60+float(duration[3]),
            'width': int(geometry[1]), 'height': int(geometry[2]), 'fps': float(fps[1]),
            'audio_codec': audio[1], 'sample_rate': int(audio[2]), 'channels': audio[3],
            'stream_description': [line.strip() for line in text.splitlines() if 'Stream #' in line]}


def is_faststart_mp4(path):
    offsets = {}
    with path.open('rb') as stream:
        while stream.tell() < path.stat().st_size:
            start = stream.tell()
            header = stream.read(8)
            if len(header) != 8:
                break
            size, tag = struct.unpack('>I4s', header)
            if size == 1:
                size = struct.unpack('>Q', stream.read(8))[0]
            if size < 8 or start+size > path.stat().st_size:
                return False
            offsets.setdefault(tag, start)
            if b'moov' in offsets and b'mdat' in offsets:
                return offsets[b'moov'] < offsets[b'mdat']
            stream.seek(start+size)
    return False


def transcode_movies(game, output, ffmpeg, temp_root):
    """Keep logical .mpg names while producing standard seekable H264/AAC MP4.

    A caller-selected fast temporary directory can avoid slow small writes on a
    removable output volume. Only one movie lives there at a time; retained
    output, logs and source identities stay under the selected output directory.
    """
    report = output / 'movie-transcodes.json'
    if report.exists():
        previous = json.loads(report.read_text(encoding='utf-8'))
        if previous['ffmpeg_sha256'] != digest(ffmpeg):
            raise RuntimeError('Existing movie report uses a different FFmpeg')
        for row in previous['files']:
            if digest(Path(row['source'])) != row['sha256'] or digest(Path(row['original_path'])) != row['source_sha256']:
                raise RuntimeError('Existing movie conversion/source identity changed')
        return previous
    output.mkdir(parents=True, exist_ok=True)
    temp_root = temp_root.resolve()
    if temp_root.is_relative_to(game):
        raise RuntimeError('Movie temporary root must be outside the original game')
    temp_root.mkdir(parents=True, exist_ok=True)
    entries, before, after = [], 0, 0
    for source in sorted((game / 'Advdata/MOVIE').glob('*.mpg')):
        relative = source.relative_to(game).as_posix()
        original_sha = digest(source)
        original_size = source.stat().st_size
        source_info = movie_probe(ffmpeg, source)
        destination = output / 'changed' / Path(relative).with_suffix('.mp4')
        if destination.exists():
            raise RuntimeError('Use a fresh movie output directory: ' + str(destination))
        destination.parent.mkdir(parents=True, exist_ok=True)
        with tempfile.TemporaryDirectory(prefix='circus-ph-movie-', dir=temp_root) as temporary:
            temporary_path = Path(temporary).resolve()
            if not temporary_path.is_relative_to(temp_root):
                raise RuntimeError('Temporary movie path escaped its selected root')
            transient = temporary_path / 'movie.mp4'
            command = [str(ffmpeg), '-hide_banner', '-loglevel', 'warning', '-nostats', '-progress', 'pipe:1',
                       '-i', str(source), '-map', '0:v:0', '-map', '0:a:0',
                       '-c:v', 'libx264', '-threads', '3', '-preset', 'fast', '-crf', '20',
                       '-profile:v', 'main', '-level:v', '3.1', '-pix_fmt', 'yuv420p', '-fps_mode', 'passthrough',
                       '-c:a', 'aac', '-b:a', '160k', '-movflags', '+faststart', str(transient)]
            encoded = subprocess.run(command, stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=True)
            (output / (source.stem + '-encode.log')).write_bytes(encoded.stderr)
            destination_info = movie_probe(ffmpeg, transient)
            if any(source_info[key] != destination_info[key] for key in ('width', 'height', 'sample_rate', 'channels')):
                raise RuntimeError('Movie geometry/audio layout changed: ' + relative)
            if abs(source_info['duration_seconds']-destination_info['duration_seconds']) > 0.20 or abs(source_info['fps']-destination_info['fps']) > 0.15:
                raise RuntimeError('Movie duration/frame-rate changed: ' + relative)
            if not destination_info['audio_codec'].startswith('aac (LC)') or not any('Video: h264' in line for line in destination_info['stream_description']):
                raise RuntimeError('Expected H264/AAC output: ' + relative)
            if not is_faststart_mp4(transient):
                raise RuntimeError('MP4 is not seekable faststart: ' + relative)
            converted = transient.stat().st_size < original_size
            if converted:
                with transient.open('rb') as reader, destination.open('xb', buffering=8*1024*1024) as writer:
                    shutil.copyfileobj(reader, writer, length=8*1024*1024)
            payload = destination if converted else source
            if digest(source) != original_sha:
                raise RuntimeError('Source movie changed during conversion: ' + relative)
            frames = re.findall(rb'^frame=(\d+)', encoded.stdout, re.M)
            entry = {'path': relative, 'source': str(payload), 'source_path': str(payload),
                     'asset': 'bundled/data/'+str(Path(relative).with_suffix('.mp4') if converted else Path(relative)).replace('\\','/'),
                     'length': payload.stat().st_size, 'sha256': digest(payload), 'source_sha256': original_sha,
                     'original_path': str(source), 'original_length': original_size, 'original_sha256': original_sha,
                     'video': {'converted': converted, 'encoding': 'mp4-h264-aac' if converted else 'original',
                               'crf': 20, 'preset': 'fast', 'aac_bitrate': 160000, 'source': source_info,
                               'output': destination_info, 'encoded_frames': int(frames[-1]) if frames else None,
                               'dimension_scaling': False, 'frame_rate_filter': False,
                               'seekable_faststart_MP4': True}}
            entry['zip_entry'] = 'assets/'+entry['asset']
            entries.append(entry)
            before += original_size
            after += entry['length']
            print('Movie', relative, original_size, '->', entry['length'], flush=True)
    if not entries:
        raise RuntimeError('No source movies found')
    result = {'schema': 1, 'files': entries, 'complete_game_manifest': False,
              'original_movie_bytes': before, 'packaged_movie_bytes': after, 'saved_bytes': before-after,
              'original_game_written': False, 'VOICE_DAT_changed': False, 'ffmpeg_sha256': digest(ffmpeg),
              'temporary_root': str(temp_root), 'temporary_movies_retained': False}
    report.write_text(json.dumps(result, ensure_ascii=False, indent=2)+'\n', encoding='utf-8')
    return result


def merge_movies(input_manifest, output, movies):
    prepared = json.loads(input_manifest.read_text(encoding='utf-8'))
    replacements = {row['path'].lower(): row for row in movies['files']}
    combined = []
    for row in prepared['files']:
        replacement = replacements.get(row['path'].lower())
        if replacement and replacement['source_sha256'] != row['original_sha256']:
            raise RuntimeError('Movie conversion does not match the prepared game source')
        combined.append(replacement or row)
    if len([row for row in prepared['files'] if row['path'].lower() in replacements]) != len(replacements):
        raise RuntimeError('Movie replacement not found in prepared game manifest')
    prepared['files'] = combined
    prepared['packaged_asset_bytes'] = sum(row['length'] for row in combined)
    prepared['saved_bytes'] = prepared['original_bytes']-prepared['packaged_asset_bytes']
    prepared['movie_transcodes'] = {key: value for key, value in movies.items() if key != 'files'}
    prepared['input_manifest'] = str(input_manifest)
    index_entries = [{key: row[key] for key in ('path','asset','length','sha256','image') if key in row} for row in combined]
    (output/'index.json').write_text(json.dumps({'schema':1,'files':index_entries},ensure_ascii=False,separators=(',',':'))+'\n',encoding='utf-8')
    prepared['index_sha256'] = digest(output/'index.json')
    target = output/'build-manifest.json'
    if target.exists():
        raise RuntimeError('Refusing to overwrite a completed merged manifest')
    target.write_text(json.dumps(prepared,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
    return prepared


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('game', type=Path)
    parser.add_argument('--output', type=Path, required=True)
    parser.add_argument('--java-home', type=Path, default=os.environ.get('JAVA_HOME'))
    parser.add_argument('--classes', type=Path, help='Existing complete portable-core desktop classes; compile only this audit as an isolated tool overlay')
    parser.add_argument('--quality', type=float, default=0.90)
    parser.add_argument('--workers', type=int, default=3, choices=(1, 2, 3, 4))
    parser.add_argument('--sample', type=int, default=0, help='Evenly spaced BG sample; 0 transcodes every BG')
    parser.add_argument('--movies-only', action='store_true', help='Convert six native movies; optionally merge with --input-manifest')
    parser.add_argument('--input-manifest', type=Path, help='Existing complete background-preparation manifest to merge with movie conversions')
    parser.add_argument('--ffmpeg', type=Path)
    parser.add_argument('--temp-root', type=Path, help='Seekable temporary movie directory; one short-lived MP4 at a time, defaults to output/tmp')
    args = parser.parse_args()
    game = args.game.resolve(strict=True)
    output = args.output.resolve()
    if output.is_relative_to(game):
        parser.error('Output must be outside the original game directory')
    if args.movies_only:
        if not args.ffmpeg:
            parser.error('--movies-only requires --ffmpeg')
        output.mkdir(parents=True, exist_ok=True)
        movies = transcode_movies(game, output, args.ffmpeg.resolve(strict=True), args.temp_root or output/'tmp')
        report = merge_movies(args.input_manifest.resolve(strict=True), output, movies) if args.input_manifest else movies
        print(json.dumps({key:value for key,value in report.items() if key!='files'},ensure_ascii=False),flush=True)
        return
    if not 0 < args.quality <= 1 or args.sample < 0:
        parser.error('Quality must be0<q<=1 and sample>=0')
    if (output / 'index.json').exists() or (output / 'bg-transcodes.json').exists():
        parser.error('Use a new output directory; existing completed outputs are retained')
    output.mkdir(parents=True, exist_ok=True)
    env = build_environment(output)
    if args.classes:
        if not args.java_home:
            parser.error('--java-home is required with --classes')
        java = args.java_home / 'bin/java.exe'
        classes = args.classes.resolve(strict=True)
        overlay = output / 'tool-classes'
        overlay.mkdir()
        source = ROOT / 'runtime/desktop/src/org/circus/core/PhAssetTranscodeAudit.java'
        subprocess.run([str(args.java_home / 'bin/javac.exe'), '-J-Dfile.encoding=UTF-8', '-J-Duser.language=en', '-Xlint:-options', '-encoding', 'UTF-8', '--release', '8', '-cp', str(classes), '-d', str(overlay), str(source)], check=True, env=env)
        classpath = str(overlay) + os.pathsep + str(classes)
    else:
        java, classes = build(str(args.java_home) if args.java_home else None, with_tests=True, build_dir=output)
        classpath = str(classes)
    command = [str(java), '-Xmx1024m', '-Djava.awt.headless=true', '-Dfile.encoding=UTF-8', '-cp', classpath, 'org.circus.core.PhAssetTranscodeAudit', str(game), str(output), str(args.quality), str(args.workers), str(args.sample)]
    subprocess.run(command, check=True, env=env)
    transcodes = json.loads((output / 'bg-transcodes.json').read_text(encoding='utf-8'))
    backgrounds = {row['path'].lower(): row for row in transcodes['results']}
    entries, private = [], []
    original_bytes = output_bytes = 0
    for n, source in enumerate(runtime_inputs(game), 1):
        path = source.relative_to(game).as_posix()
        original_size = source.stat().st_size
        row = backgrounds.get(path.lower())
        original_sha = row['source_sha256'] if row else digest(source)
        changed = row is not None and row['converted']
        packaged = output / row['output_relative'] if changed else source
        length = row['output_bytes'] if changed else original_size
        checksum = row['output_sha256'] if changed else original_sha
        asset = 'bundled/data/' + (path.rsplit('.', 1)[0] + '.jpg' if changed else path)
        entry = {'path': path, 'asset': asset, 'length': length, 'sha256': checksum, 'original_length': original_size, 'original_sha256': original_sha}
        if changed:
            entry['image'] = row['image']
        entries.append(entry)
        build_entry = {'path': path, 'asset': asset, 'zip_entry': 'assets/' + asset, 'source': str(packaged), 'source_path': str(packaged), 'length': length, 'sha256': checksum, 'source_sha256': original_sha, 'original_path': str(source), 'original_length': original_size, 'original_sha256': original_sha}
        if changed:
            build_entry['image'] = row['image']
        private.append(build_entry)
        original_bytes += original_size
        output_bytes += length
        if n % 250 == 0:
            print('Indexed', n, 'runtime inputs', flush=True)
    folded = [row['asset'].lower() for row in entries]
    if len(set(folded)) != len(folded):
        raise RuntimeError('Case-colliding prepared asset names')
    index = {'schema': 1, 'files': entries}
    (output / 'index.json').write_text(json.dumps(index, ensure_ascii=False, separators=(',', ':')) + '\n', encoding='utf-8')
    manifest = {'schema': 1, 'game': str(game), 'quality': args.quality, 'sample': args.sample, 'files': private, 'original_bytes': original_bytes, 'packaged_asset_bytes': output_bytes, 'saved_bytes': original_bytes-output_bytes, 'original_game_written': False, 'unchanged_files_copied': False, 'background_transcodes': {key: value for key, value in transcodes.items() if key != 'results'}, 'index_sha256': digest(output / 'index.json')}
    (output / 'build-manifest.json').write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    print(json.dumps({key: value for key, value in manifest.items() if key != 'files'}, ensure_ascii=False), flush=True)


if __name__ == '__main__':
    main()
