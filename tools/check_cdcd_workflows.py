"""Run CDCD/CDCD2 original menus with isolated saves and private range captures."""
import argparse
from concurrent.futures import ThreadPoolExecutor
import hashlib
import json
from pathlib import Path
import subprocess

from build_desktop import build, build_environment, build_root, ROOT


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--cdcd', type=Path)
    parser.add_argument('--cdcd2', type=Path)
    parser.add_argument('--cdcd-action', action='append', default=[])
    parser.add_argument('--cdcd2-action', action='append', default=[])
    parser.add_argument('--java-home', type=Path, required=True)
    parser.add_argument('--classes', type=Path)
    parser.add_argument('--build-root', type=Path, required=True)
    parser.add_argument('--out', type=Path, required=True)
    parser.add_argument('--lines', type=int, default=30)
    parser.add_argument('--discover', action='store_true')
    args = parser.parse_args()
    if not args.cdcd and not args.cdcd2:
        parser.error('Select at least one game')
    generated = build_root(args.build_root)
    out = args.out.resolve()
    games = [(name, path.resolve(strict=True), actions, exe) for name, path, actions, exe in
             [('cdcd', args.cdcd, args.cdcd_action, 'CDCD.EXE'),
              ('cdcd2', args.cdcd2, args.cdcd2_action, 'CDCD2.exe')] if path]
    if out.exists() or any(out.is_relative_to(game) for _, game, _, _ in games):
        parser.error('Use a new output directory outside the games')
    out.mkdir(parents=True)
    if args.classes:
        java, classes = args.java_home/'bin/java.exe', args.classes.resolve(strict=True)
    else:
        java, classes = build(args.java_home, with_tests=True, build_dir=generated)

    def run(item):
        name, game, actions, exe = item
        dest = out/name
        command = [str(java), '-Xmx256m', '-Dfile.encoding=UTF-8', '-Djava.awt.headless=true',
                   '-cp', str(classes), 'org.circus.core.CdcdDesktopAudit', str(game), str(dest),
                   '--exe', exe, '--lines', str(args.lines), '--discover', str(args.discover).lower()]
        for action in actions:
            command += ['--action', action]
        with (out/(name+'.stdout.log')).open('wb') as stdout, (out/(name+'.stderr.log')).open('wb') as stderr:
            process = subprocess.run(command, cwd=ROOT, env=build_environment(generated), stdout=stdout, stderr=stderr, timeout=900)
        report = dest/'report.json'
        record = {'exit_code': process.returncode, 'command': command}
        if report.exists():
            raw = report.read_bytes()
            record.update(report=json.loads(raw), report_sha256=hashlib.sha256(raw).hexdigest())
        print(name, process.returncode, flush=True)
        return name, record

    with ThreadPoolExecutor(max_workers=2) as pool:
        results = dict(pool.map(run, games))
    receipt = {'checks': results, 'classes': str(classes), 'discovery_only': args.discover,
               'original_executables_launched': False, 'original_game_directories_written': False,
               'scope': 'Production desktop rendering/input, simulated media completion; private original-data packs excluded from APK/Git.'}
    (out/'result.json').write_text(json.dumps(receipt, ensure_ascii=False, indent=2)+'\n', encoding='utf-8')
    raise SystemExit(any(check['exit_code'] or not check.get('report', {}).get('pass') for check in results.values()))


if __name__ == '__main__':
    main()
