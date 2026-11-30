"""Extract the primary Windows EXE icon as PNG, without loading/executing it."""
import argparse
import hashlib
import io
import json
from pathlib import Path
import struct

def extract_icon(executable, output):
    import pefile
    from PIL import Image
    executable, output = Path(executable).resolve(strict=True), Path(output).resolve()
    if output.is_relative_to(executable.parent):
        raise ValueError('Icon output must be outside the original game directory')
    raw = executable.read_bytes()
    pe = pefile.PE(data=raw, fast_load=True)
    try:
        pe.parse_data_directories(directories=[pefile.DIRECTORY_ENTRY['IMAGE_DIRECTORY_ENTRY_RESOURCE']])
        resources = {}
        for kind in pe.DIRECTORY_ENTRY_RESOURCE.entries:
            if kind.id not in (3, 14):
                continue
            for name in kind.directory.entries:
                for language in name.directory.entries:
                    data = language.data.struct
                    resources[(kind.id, name.id, language.id)] = pe.get_data(data.OffsetToData, data.Size)
        groups = sorted((key, data) for key, data in resources.items() if key[0] == 14)
        if not groups:
            raise ValueError('EXE contains no RT_GROUP_ICON')
        group, data = groups[0]
        reserved, kind, count = struct.unpack_from('<HHH', data)
        if reserved != 0 or kind != 1 or count < 1 or count > 256 or len(data) < 6 + count * 14:
            raise ValueError('Invalid group icon directory')
        candidates = []
        for number in range(count):
            w, h, colors, zero, planes, bits, size, identity = struct.unpack_from('<BBBBHHIH', data, 6+number*14)
            image = resources.get((3, identity, group[2]))
            if image is None or len(image) != size:
                raise ValueError('Referenced RT_ICON payload is missing or truncated')
            candidates.append((w or 256, h or 256, bits, planes, colors, identity, image))
        w, h, bits, planes, colors, identity, image = max(candidates, key=lambda value: (value[0]*value[1], value[2]))
        ico = struct.pack('<HHHBBBBHHII', 0, 1, 1, w % 256, h % 256, colors, 0, planes, bits, len(image), 22) + image
        decoded = Image.open(io.BytesIO(ico)).convert('RGBA')
        if decoded.size != (w, h):
            raise ValueError('Extracted icon dimensions disagree with PE directory')
        output.parent.mkdir(parents=True, exist_ok=True)
        if output.exists():
            raise ValueError('Refusing to overwrite an extracted icon')
        decoded.save(output, format='PNG')
        return {'executable': str(executable), 'executable_sha256': hashlib.sha256(raw).hexdigest(), 'group_id': group[1], 'language_id': group[2], 'icon_id': identity, 'width': w, 'height': h, 'source_bits': bits, 'source_RT_ICON_sha256': hashlib.sha256(image).hexdigest(), 'PNG': str(output), 'PNG_sha256': hashlib.sha256(output.read_bytes()).hexdigest(), 'RGBA_sha256': hashlib.sha256(decoded.tobytes()).hexdigest(), 'original_executable_executed_or_written': False}
    finally:
        pe.close()

if __name__ == '__main__':
    cli=argparse.ArgumentParser(description=__doc__)
    cli.add_argument('executable',type=Path)
    cli.add_argument('--output',type=Path,required=True)
    args=cli.parse_args()
    result=extract_icon(args.executable,args.output)
    args.output.with_suffix('.json').write_text(json.dumps(result,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
    print(json.dumps(result,ensure_ascii=False))
