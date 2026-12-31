"""Maintain local Oracle without putting credentials in command-line arguments."""
import argparse
import os
from pathlib import Path
import re
import subprocess
from urllib.parse import urlsplit
import yaml

ROOT = Path(__file__).resolve().parents[2]


def run_sql(commands):
    """Execute SQL only against the configured loopback database; redact credentials."""
    _, descriptor, username, password = connection_settings()
    payload = ('SET ECHO OFF\nSET DEFINE OFF\nSET HEADING OFF\nSET FEEDBACK OFF\n'
               'SET PAGESIZE 0\nSET LINESIZE 32767\nSET TRIMSPOOL ON\n'
               'WHENEVER OSERROR EXIT FAILURE ROLLBACK\n'
               'WHENEVER SQLERROR EXIT FAILURE ROLLBACK\n'
               f'CONNECT "{username}"/"{password}"@"{descriptor}"\n' + commands + '\nEXIT\n')
    environment = os.environ.copy()
    environment['ORACLE_HOME'] = 'D:/Oracle/product/26ai/dbhomeFree'
    environment['NLS_LANG'] = 'AMERICAN_AMERICA.AL32UTF8'
    environment['TNS_ADMIN'] = str(ROOT / 'component-hub-server/.oracle-client')
    result = subprocess.run(['D:/Oracle/product/26ai/dbhomeFree/bin/sqlplus.exe', '-S', '-L', '/nolog'],
                            input=payload.encode('utf-8'), stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                            env=environment, timeout=120)
    output = result.stdout.decode('utf-8', errors='replace')
    output = output.replace(password, '[REDACTED]') if password else output
    # SQL*Plus command errors need checking as well as Oracle/OS exit status.
    if result.returncode or re.search(r'(?m)^\s*(?:SP2-|ORA-|TNS-)', output):
        raise RuntimeError(output)
    return output


def schema_check():
    """Compare declared object and column coverage with the current local schema."""
    ddl = (ROOT / 'component-hub-server/db/oracle/ddl.sql').read_text(encoding='utf-8')
    expected = set()
    for table, body in re.findall(r'^CREATE TABLE (\w+) \((.*?)^\);', ddl, re.M | re.S):
        expected.add(f'TABLE|{table}')
        for column in re.findall(r'^\s+(\w+)\s+(?:NUMBER|VARCHAR2|CHAR|CLOB|TIMESTAMP|DATE|BLOB)\b', body, re.M):
            expected.add(f'COLUMN|{table}|{column}')
    for kind, name in re.findall(r'^CREATE (?:OR REPLACE |UNIQUE )?(INDEX|SEQUENCE|TRIGGER) (\w+)', ddl, re.M):
        expected.add(f'{kind}|{name}')
    for name in re.findall(r'\bCONSTRAINT (\w+)', ddl):
        expected.add(f'CONSTRAINT|{name}')
    output = run_sql("""
SELECT 'TABLE|' || TABLE_NAME FROM USER_TABLES;
SELECT 'COLUMN|' || TABLE_NAME || '|' || COLUMN_NAME FROM USER_TAB_COLUMNS;
SELECT 'INDEX|' || INDEX_NAME FROM USER_INDEXES WHERE STATUS='VALID';
SELECT 'SEQUENCE|' || SEQUENCE_NAME FROM USER_SEQUENCES;
SELECT 'TRIGGER|' || TRIGGER_NAME FROM USER_TRIGGERS WHERE STATUS='ENABLED';
SELECT 'CONSTRAINT|' || CONSTRAINT_NAME FROM USER_CONSTRAINTS WHERE STATUS='ENABLED' AND VALIDATED='VALIDATED';
SELECT 'INVALID|' || OBJECT_TYPE || '|' || OBJECT_NAME FROM USER_OBJECTS WHERE STATUS='INVALID';
""")
    actual = {line.strip() for line in output.splitlines() if '|' in line}
    missing = sorted(expected - actual)
    invalid = sorted(line for line in actual if line.startswith('INVALID|'))
    print(f'SCHEMA_EXPECTED_ITEMS|{len(expected)}')
    print('\n'.join('MISSING|' + item for item in missing))
    print('\n'.join(invalid))
    print(f'SCHEMA_MISSING|{len(missing)}\nSCHEMA_INVALID|{len(invalid)}')
    return 1 if missing or invalid else 0


def connection_settings():
    """Read the local profile only and refuse non-loopback Oracle targets."""
    source = ROOT / 'component-hub-server/src/main/resources/application-local.yml'
    config = yaml.safe_load(source.read_text(encoding='utf-8'))['spring']['datasource']

    def expand(value):
        return re.sub(r'\$\{([^:}]+)(?::([^}]*))?\}',
                      lambda match: os.environ.get(match[1], match[2] or ''), str(value))

    url = expand(config['url'])
    descriptor = url.removeprefix('jdbc:oracle:thin:@')
    address = urlsplit(descriptor)
    if address.hostname not in ('localhost', '127.0.0.1', '::1'):
        raise RuntimeError('This helper only connects to the local Oracle database')
    username, password = expand(config['username']), expand(config['password'])
    if any(char in username + password + descriptor for char in '\r\n"'):
        raise RuntimeError('Unsupported local connection value')
    return url, descriptor, username, password


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    modes = parser.add_mutually_exclusive_group()
    modes.add_argument('--clear', action='store_true')
    modes.add_argument('--schema-check', action='store_true')
    modes.add_argument('--upgrade', action='store_true')
    args = parser.parse_args()
    if args.schema_check:
        raise SystemExit(schema_check())
    if args.upgrade:
        script = ROOT / 'component-hub-server/deploy/production/prepare-reliability.sql'
        print(run_sql(f'ALTER SESSION SET DDL_LOCK_TIMEOUT=10;\n@"{script.as_posix()}"'))
        raise SystemExit(schema_check())
    if args.clear:
        url, _, username, password = connection_settings()
        repository = Path.home() / '.m2/repository'
        artifacts = [
            ('com/oracle/database/jdbc/ojdbc11', 'ojdbc11', '23.26.2.0.0'),
            ('com/oracle/database/nls/orai18n', 'orai18n', '23.26.2.0.0'),
            ('com/fasterxml/jackson/core/jackson-databind', 'jackson-databind', '2.19.1'),
            ('com/fasterxml/jackson/core/jackson-core', 'jackson-core', '2.19.1'),
            ('com/fasterxml/jackson/core/jackson-annotations', 'jackson-annotations', '2.19.1'),
        ]
        jars = []
        for folder, name, version in artifacts:
            artifact = repository / folder / version / f'{name}-{version}.jar'
            if not artifact.is_file():
                raise RuntimeError('Missing local JDBC or JSON dependency')
            jars.append(artifact)
        environment = os.environ.copy()
        environment['COMPONENT_HUB_LOCAL_DB_URL'] = url
        environment['COMPONENT_HUB_LOCAL_DB_USER'] = username
        environment['COMPONENT_HUB_LOCAL_DB_PASSWORD'] = password
        command = ['java', '-Dfile.encoding=UTF-8', '--class-path', os.pathsep.join(map(str, jars)),
                   str(ROOT / 'test-data/tools/ClearLocalDrafts.java'), str(ROOT)]
        result = subprocess.run(command, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                                env=environment, timeout=180)
        output = result.stdout.decode('utf-8', errors='replace')
        print(output.replace(password, '[REDACTED]') if password else output)
        raise SystemExit(result.returncode)
    else:
        commands = """
SET PAGESIZE 200
SET LINESIZE 240
SET FEEDBACK OFF
SELECT 'DATABASE|' || SYS_CONTEXT('USERENV','DB_NAME') || '|' || SYS_CONTEXT('USERENV','CON_NAME')
       || '|' || SYS_CONTEXT('USERENV','SERVER_HOST') || '|' || USER FROM DUAL;
SELECT 'TARGET_DRAFTS|' || COUNT(*) FROM COMPONENT
 WHERE STATUS='DRAFT' AND PUBLISHED_AT IS NULL AND MAINTAINER_NAME='系统自动生成';
SELECT 'COMPONENTS|' || STATUS || '|' || COUNT(*) FROM COMPONENT GROUP BY STATUS ORDER BY STATUS;
SELECT 'USERS|' || COUNT(*) FROM SYS_USER;
SELECT 'REPOSITORIES|' || COUNT(*) FROM SYSTEM_REPOSITORY;
SELECT 'SCAN_ENABLED|' || ENABLED FROM AUTO_DRAFT_SETTING;
"""
    print(run_sql(commands))


if __name__ == '__main__':
    main()
