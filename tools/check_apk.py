"""Inspect the actual built APK, not only its source."""
import hashlib
import struct
import sys
import zipfile
import zlib
from pathlib import Path
p=Path(sys.argv[1])
with zipfile.ZipFile(p) as z:
    assert z.testzip() is None
    assert z.read("META-INF/xposed/java_init.list").decode().strip()=="com.s23hype.iosvolume.ModuleMain"
    assert z.read("META-INF/xposed/scope.list").decode().split()==["com.android.systemui"]
    props=z.read("META-INF/xposed/module.prop").decode()
    assert "targetApiVersion=102" in props and "staticScope=true" in props
    assert "AndroidManifest.xml" in z.namelist()
    dex=[n for n in z.namelist() if n.endswith(".dex")]
    assert dex
    for name in dex:
        d=z.read(name)
        assert d.startswith(b"dex\n"),name
        assert hashlib.sha1(d[32:]).digest()==d[12:32],name
        assert zlib.adler32(d[12:])==struct.unpack_from("<I",d,8)[0],name
        assert struct.unpack_from("<I",d,32)[0]==len(d),name
    print(f"PASS: ZIP integrity, {len(dex)} DEX headers/checksums, manifest and LSPosed metadata")
print("SHA256:",hashlib.sha256(p.read_bytes()).hexdigest())
