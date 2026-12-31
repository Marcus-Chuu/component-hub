"""Count production source lines while preserving strings and excluding comments and blank lines.

Run from any directory. Use --output to save a comparable JSON snapshot.
Generated assets, dependencies, tests, configuration and lock files are outside the measured roots.
"""
import argparse
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
EXTENSIONS = {'.java', '.xml', '.js', '.cjs', '.mjs', '.ts', '.vue', '.css', '.html'}


def effective_lines(source, markup=False):
    """Remove comments without interpreting comment delimiters inside quoted or text-block literals."""
    output = []
    index = 0
    state = None
    while index < len(source):
        if state in ('/*', '<!--', '//'):
            end = {'/*': '*/', '<!--': '-->', '//': '\n'}[state]
            if source.startswith(end, index):
                if state == '//':
                    output.append('\n')
                index += len(end)
                state = None
            else:
                if source[index] == '\n':
                    output.append('\n')
                index += 1
        elif state:
            if source.startswith(state, index):
                output.append(state)
                index += len(state)
                state = None
            elif source[index] == '\\' and state != '"""':
                output.append(source[index:index + 2])
                index += 2
            else:
                output.append(source[index])
                index += 1
        else:
            token = next((item for item in ('<!--', '/*', '//', '"""', '"', "'", '`')
                          if source.startswith(item, index) and (item != '<!--' or markup)), None)
            if token:
                state = token
                if token not in ('<!--', '/*', '//'):
                    output.append(token)
                index += len(token)
            else:
                output.append(source[index])
                index += 1
    return sum(bool(line.strip()) for line in ''.join(output).splitlines())


def snapshot():
    """Measure hand-maintained backend and frontend runtime sources with the same exclusions."""
    result = {}
    for name, folder in [('backend', 'component-hub-server/src/main'), ('frontend', 'component-hub-web/src')]:
        files = {}
        for path in sorted((ROOT / folder).rglob('*')):
            if path.suffix not in EXTENSIONS or any(part in {'node_modules', 'target', 'dist', '__tests__'} for part in path.parts):
                continue
            if any(marker in path.name for marker in ('.spec.', '.test.', '.min.', '.d.ts')):
                continue
            source = path.read_text(encoding='utf-8-sig')
            files[str(path.relative_to(ROOT)).replace('\\', '/')] = effective_lines(source, path.suffix in {'.vue', '.html', '.xml'})
        result[name] = {'files': len(files), 'effectiveLines': sum(files.values()), 'perFile': files}
    return result


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--output', type=Path)
    options = parser.parse_args()
    data = snapshot()
    if options.output:
        options.output.parent.mkdir(parents=True, exist_ok=True)
        options.output.write_text(json.dumps(data, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    print(json.dumps({key: {name: value for name, value in item.items() if name != 'perFile'} for key, item in data.items()}, ensure_ascii=False))
