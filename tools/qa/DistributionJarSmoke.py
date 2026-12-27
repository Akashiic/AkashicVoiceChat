import json
import struct
import sys
import zipfile
from pathlib import PurePosixPath

if len(sys.argv) != 2:
    raise SystemExit("usage: DistributionJarSmoke.py <akashicvoicechat.jar>")

jar = sys.argv[1]
expected_jni = {
    "com/plasmoverse/opus/OpusDecoder.class",
    "com/plasmoverse/opus/OpusEncoder.class",
    "com/plasmoverse/opus/OpusException.class",
    "com/plasmoverse/opus/OpusLibrary.class",
    "com/plasmoverse/opus/OpusMode.class",
}
expected_natives = {
    "natives/linux-aarch64/libopus_jni_rust.so",
    "natives/linux-x86/libopus_jni_rust.so",
    "natives/linux-x86_64/libopus_jni_rust.so",
    "natives/mac-aarch64/libopus_jni_rust.dylib",
    "natives/mac-x86_64/libopus_jni_rust.dylib",
    "natives/win-x86/opus_jni_rust.dll",
    "natives/win-x86_64/opus_jni_rust.dll",
}
required_notices = {
    "META-INF/licenses/rnnoise/COPYING",
    "META-INF/licenses/rnnoise/PROVENANCE.txt",
    "META-INF/licenses/Concentus-LICENSE.txt",
    "META-INF/licenses/native-opus/THIRD-PARTY.txt",
    "META-INF/licenses/native-opus/LICENSE-PROVENANCE.txt",
    "META-INF/licenses/native-opus/opus-jni-rust-1.0.4/LICENSE",
    "META-INF/licenses/native-opus/crates/opusic-sys-0.7.3/opus/COPYING",
}

with zipfile.ZipFile(jar) as zf:
    names = set(zf.namelist())
    mod = json.loads(zf.read("mcmod.info"))["modList"][0]
    if (mod["modid"], mod["name"]) != ("akashicvoicechat", "AkashicVoiceChat"):
        raise SystemExit("unexpected Forge mod identity")
    required = {
        "dev/akashic/voicechat/AkashicVoiceChat.class",
        "dev/akashic/voicechat/network/AkashicVoiceChatChannel.class",
        "dev/akashic/voicechat/network/packets/AkashicVoiceChatPacketRequestSecret.class",
        "dev/akashic/voicechat/common/AkashicVoiceChatMicFramePacket.class",
        "dev/akashic/voicechat/client/gui/GuiVoiceChatHub.class",
        "dev/akashic/voicechat/client/gui/JadeLayout.class",
        "dev/akashic/voicechat/client/gui/widget/IconRenderer.class",
        "assets/akashicvoicechat/textures/gui/brisa.png",
        "assets/akashicvoicechat/textures/gui/brisa.png.mcmeta",
        "assets/akashicvoicechat/textures/gui/gelo.png",
        "assets/akashicvoicechat/textures/gui/gelo.png.mcmeta",
        "assets/akashicvoicechat/textures/gui/jade.png",
        "assets/akashicvoicechat/lang/en_US.lang",
        "assets/akashicvoicechat/lang/de_DE.lang",
        "assets/akashicvoicechat/lang/pt_BR.lang",
    }
    for theme in ("brisa", "gelo", "jade"):
        variants = (("", 128),) if theme == "jade" else (("", 512), ("_256", 256), ("_128", 128))
        for suffix, size in variants:
            texture = f"assets/akashicvoicechat/textures/gui/{theme}{suffix}.png"
            if struct.unpack(">II", zf.read(texture)[16:24]) != (size, size):
                raise SystemExit("incorrect icon resolution: " + texture)
            if not json.loads(zf.read(texture + ".mcmeta"))["texture"]["blur"]:
                raise SystemExit("missing linear filtering: " + texture)
    if required - names:
        raise SystemExit("missing AkashicVoiceChat entries: %r" % sorted(required - names))
    if any(n.startswith(("dev/akashic/voice/", "assets/akashicvoice/")) for n in names):
        raise SystemExit("stale namespace in distribution")
    jni = {n for n in names if n.startswith("com/plasmoverse/opus/") and n.endswith(".class")}
    natives = {n for n in names if n.startswith("natives/") and n.endswith((".dll", ".so", ".dylib"))}
    if jni != expected_jni:
        raise SystemExit("unexpected JNI class set: %r" % sorted(jni))
    if any("shadow/com/plasmoverse/opus" in n for n in names):
        raise SystemExit("JNI classes were relocated; native symbols will not bind")
    if natives != expected_natives:
        raise SystemExit("unexpected native binary set: %r" % sorted(natives))
    missing_notices = required_notices - names
    if missing_notices:
        raise SystemExit("missing license notices: %r" % sorted(missing_notices))
    majors = {"mod": set(), "libraries": set()}
    for name in names:
        if not name.endswith(".class"):
            continue
        data = zf.read(name)[:8]
        if len(data) != 8 or data[:4] != b"\xca\xfe\xba\xbe":
            raise SystemExit("invalid class header: " + name)
        shaded = "/shadow/" in name or not name.startswith("dev/akashic/voicechat/")
        majors["libraries" if shaded else "mod"].add(struct.unpack(">H", data[6:8])[0])
    if majors["mod"] != {65}:
        raise SystemExit("mod classes are not exclusively Java 21 bytecode: %r" % sorted(majors["mod"]))
    if max(majors["libraries"]) > 65:
        raise SystemExit("a bundled library needs a newer Java than 21: %r" % sorted(majors["libraries"]))

    inventory = zf.read("META-INF/licenses/native-opus/THIRD-PARTY.txt").decode("utf-8")
    checked = 0
    for line in inventory.splitlines():
        if " | " not in line or line.startswith("Package") or line.startswith("---"):
            continue
        cols = [part.strip() for part in line.split("|")]
        if len(cols) < 4:
            continue
        name, version = cols[0], cols[1]
        if name in ("opus", "opus-jni-rust"):
            continue
        prefix = "META-INF/licenses/native-opus/crates/%s-%s/" % (name, version)
        notices = [n for n in names if n.startswith(prefix) and PurePosixPath(n).name.upper().startswith(("LICENSE", "COPYING"))]
        if not notices:
            raise SystemExit("no bundled license notice for %s %s" % (name, version))
        checked += 1

print(
    "distribution-jar-smoke-ok classes=%d jni=%d natives=%d notices=%d inventory=%d"
    % (sum(1 for n in names if n.endswith(".class")), len(expected_jni), len(expected_natives), len(required_notices), checked)
)
