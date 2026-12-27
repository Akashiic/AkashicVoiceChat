"""Compile recovery regression tests with a JDK 21, the Java of the modpack; never open audio hardware.

Run `./gradlew assemble qaClasspath` first: it builds the classes and writes the class paths used here.
"""
from pathlib import Path
from concurrent.futures import ThreadPoolExecutor
import argparse, hashlib, json, os, subprocess, re

root = Path(__file__).resolve().parents[2]
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('label')
parser.add_argument('--all-smokes', action='store_true')
parser.add_argument('--jobs', type=int, default=min(3, os.cpu_count() or 1), help='programs to run at the same time')
args = parser.parse_args()
if not args.label.replace('-', '').replace('_', '').isalnum():
    parser.error('invalid label')
run = root / 'audit' / 'qa-runs' / args.label
run.mkdir(parents=True, exist_ok=False)
status = {'state': 'STARTING', 'runner_pid': os.getpid()}
def save():
    temporary = run / 'status.tmp'
    temporary.write_text(json.dumps(status, indent=2), encoding='utf-8')
    temporary.replace(run / 'status.json')
save()
homes = [Path(os.environ[name]) for name in ('JAVA21_HOME', 'JAVA_HOME', 'JAVA_HOME_21_X64') if os.environ.get(name)]
for folder in ('C:/Program Files/Eclipse Adoptium', 'C:/Program Files/Java', '/usr/lib/jvm'):
    homes += sorted(Path(folder).glob('*21*'))
java_home = None
for home in homes:
    executable = home / 'bin' / ('javac.exe' if os.name == 'nt' else 'javac')
    if executable.is_file():
        result = subprocess.run([str(executable), '-version'], capture_output=True, timeout=10)
        if b'javac 21' in result.stdout + result.stderr:
            java_home = home
            break
if java_home is None:
    status.update(state='BLOCKED', reason='Set JAVA21_HOME to a JDK 21')
    save()
    raise SystemExit(2)
def gradle_path(name):
    """A class path written by the Gradle task qaClasspath."""
    file = root / 'build/qa' / (name + '-classpath.txt')
    if not file.is_file():
        status.update(state='BLOCKED', reason='Run ./gradlew assemble qaClasspath first')
        save()
        raise SystemExit(2)
    return file.read_text().strip()


libraries = gradle_path('compile')
client = 'src/main/java/dev/akashic/voicechat/client/'
sources = [client + 'VoiceClient.java', client + 'MicCapture.java',
           client + 'jitter/OpusJitterBuffer.java', 'tools/qa/MicSequenceRecoverySmoke.java']
optional = [client + 'audio/capture/MicCaptureSession.java', 'tools/qa/MicCaptureSessionSmoke.java']
sources += [name for name in optional if (root / name).is_file()]
sources += [client + 'MicRetryPolicy.java', client + 'audio/MicLevelMonitor.java'] + [
    client + 'audio/capture/' + name + '.java' for name in ('AudioCaptureBackend', 'AudioCaptureBackends',
    'AudioCaptureDevice', 'AutoCaptureBackend', 'JavaSoundCaptureBackend', 'MicrophoneNames', 'OpenALCaptureBackend')]
sources += ['tools/qa/MicAutoDetectSmoke.java', 'tools/qa/MicSupervisionSmoke.java']
if args.all_smokes:
    for base in (root / 'src/main/java', root / 'shared/client-protocol/src/main/java'):
        sources += [path.relative_to(root).as_posix() for path in sorted(base.rglob('*.java'))]
    sources += [path.relative_to(root).as_posix() for path in sorted((root / 'tools/qa').glob('*Smoke.java'))]
    sources.append('tools/qa/QualityTestEnvironment.java')
    sources = list(dict.fromkeys(sources))
status.update(java_home=str(java_home), source_sha256={})
inputs = []
for name in sources:
    data = (root / name).read_bytes()
    status['source_sha256'][name] = hashlib.sha256(data).hexdigest()
    target = run / 'src' / name
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_bytes(data)
    inputs.append(str(target))
classes = run / 'classes'
classes.mkdir()
classpath = os.pathsep.join([str(classes), str(root / 'build/classes/java/main'),
    str(root / 'build/classes/java/injectedTags'),
    str(root / 'build/resources/main'), libraries])
java = str(java_home / 'bin' / ('java.exe' if os.name == 'nt' else 'java'))
javac = str(java_home / 'bin' / ('javac.exe' if os.name == 'nt' else 'javac'))
commands = [[javac, '-encoding', 'UTF-8', '-sourcepath', '', '-implicit:none',
    '-cp', classpath, '-d', str(classes)] + inputs,
    [java, '-cp', classpath, 'dev.akashic.voicechat.client.MicSequenceRecoverySmoke']]
if (root / 'tools/qa/MicCaptureSessionSmoke.java').is_file():
    commands.append([java, '-cp', classpath,
        'dev.akashic.voicechat.client.audio.capture.MicCaptureSessionSmoke'])
commands.append([java, '-cp', classpath, 'dev.akashic.voicechat.client.audio.capture.MicAutoDetectSmoke'])
commands.append([java, '-cp', classpath, 'dev.akashic.voicechat.client.MicSupervisionSmoke'])
openal = []
if args.all_smokes:
    for name in sources:
        path = root / name
        if not name.startswith('tools/qa/') or not path.name.endswith('Smoke.java'):
            continue
        if path.name in ('MicSequenceRecoverySmoke.java', 'MicCaptureSessionSmoke.java',
                         'MicAutoDetectSmoke.java', 'MicSupervisionSmoke.java'):
            continue
        text = path.read_text(encoding='utf-8')
        package = re.search(r'^package ([\w.]+);', text, re.MULTILINE)
        main = (package.group(1) + '.' if package else '') + path.stem
        cp = classpath
        if path.stem == 'CodecBackendStrictSmoke':
            cp = os.pathsep.join(item for item in classpath.split(os.pathsep) if 'opus-jni-rust' not in item)
        if path.stem.startswith('OpenAl'):
            openal.append(main)
            continue
        commands.append([java, '-cp', cp, main])
    commands.append([java, '-cp', classpath, 'CodecBackendSmoke', 'java', 'java-concentus'])
if openal:
    # Sound runs on the LWJGL 3 of the modpack, with OpenAL Soft's silent device.
    launcher = run / 'launcher'
    launcher.mkdir()
    asm = gradle_path('asm')
    subprocess.run([javac, '-nowarn', '-cp', asm, '-d', str(launcher), str(root / 'tools/qa/Lwjgl3Launcher.java')], check=True)
    old = [item for item in classpath.split(os.pathsep) if not Path(item).name.startswith('lwjgl')]
    modern = os.pathsep.join(old + [gradle_path('lwjgl3')])
    for main in openal:
        commands.append([java, '-cp', asm + os.pathsep + str(launcher), 'Lwjgl3Launcher', modern, main])
status['compile_source_count'] = len(inputs)
status['test_mains'] = [command[-1:] if 'Lwjgl3Launcher' in command else command[3:] for command in commands[1:]]


def execute(command):
    """Runs one step; its output is kept apart so that parallel steps do not mix in the log."""
    try:
        done = subprocess.run(command, cwd=root, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=120,
                              env={'ALSOFT_DRIVERS': 'null', **os.environ})
        return done.returncode, done.stdout
    except subprocess.TimeoutExpired as error:
        return 124, (error.stdout or b'') + b'\nTIMEOUT after 120 s\n'


try:
    with (run / 'qa.log').open('wb') as log:
        status.update(state='COMPILING', executable=javac)
        save()
        code, output = execute(commands[0])
        log.write(output)
        failed = ['javac'] if code else []
        if not failed:
            status['state'] = 'RUNNING'
            save()
            with ThreadPoolExecutor(max_workers=args.jobs) as pool:
                for main, (code, output) in zip(status['test_mains'], pool.map(execute, commands[1:])):
                    log.write(('\n=== %s exit=%d\n' % (' '.join(main), code)).encode())
                    log.write(output)
                    if code:
                        failed.append(' '.join(main))
        status.update(state='FAIL' if failed else 'PASS', failed=failed, exit_code=1 if failed else 0)
except Exception as error:
    status.update(state='ERROR', error=repr(error), exit_code=2)
finally:
    save()
for name in status.get('failed', []):
    print('FAILED', name)
print('MIC_RECOVERY_QA', status['state'], str(run / 'status.json'), flush=True)
raise SystemExit(status.get('exit_code', 1))
