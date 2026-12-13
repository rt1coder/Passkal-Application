import struct, zipfile, sys, os
def axml(code, name, pkg):
    strs = ["versionCode", "versionName", "package", "manifest", name, pkg, "android", "http://schemas.android.com/apk/res/android"]
    data = b""; offs = []
    for s in strs:
        offs.append(len(data))
        u = s.encode("utf-16-le")
        data += struct.pack("<H", len(s)) + u + b"\x00\x00"
    while len(data) % 4: data += b"\x00"
    hsize = 28
    start = hsize + 4 * len(strs)
    pool = struct.pack("<HHIIIIII", 0x0001, hsize, start + len(data), len(strs), 0, 0, start, 0) + b"".join(struct.pack("<I", o) for o in offs) + data
    resmap = struct.pack("<HHI", 0x0180, 8, 8 + 8) + struct.pack("<II", 0x0101021b, 0x0101021c)
    NS = 7
    def attr(nameidx, raw, dtype, d):
        return struct.pack("<IIIHBBI", NS, nameidx, raw, 8, 0, dtype, d)
    attrs = attr(0, 0xffffffff, 0x10, code) + attr(1, 4, 0x03, 4) + attr(2, 5, 0x03, 5)
    el = struct.pack("<HHIII", 0x0102, 16, 16 + 20 + len(attrs), 1, 0xffffffff) + struct.pack("<IIHHHHHH", 0xffffffff, 3, 20, 20, 3, 0, 0, 0) + attrs
    body = pool + resmap + el
    return struct.pack("<HHI", 0x0003, 8, 8 + len(body)) + body
def rebuild(src, dst, code, name):
    zin = zipfile.ZipFile(src)
    zout = zipfile.ZipFile(dst, "w", zipfile.ZIP_DEFLATED)
    for it in zin.infolist():
        b = zin.read(it.filename)
        if it.filename == "AndroidManifest.xml": b = axml(code, name, "com.Passkalchannel")
        zout.writestr(it, b)
    zout.close()
src = sys.argv[1]; out = sys.argv[2]
rebuild(os.path.join(src, "good.apk"), os.path.join(out, "good.apk"), 10, "1.0")
rebuild(os.path.join(src, "bad.apk"), os.path.join(out, "bad.apk"), 10, "1.0")
rebuild(os.path.join(src, "base.apk"), os.path.join(out, "base.apk"), 11, "1.1")
open(os.path.join(out, "wrongpkg.apk"), "wb").close()
z = zipfile.ZipFile(os.path.join(src, "good.apk")); zout = zipfile.ZipFile(os.path.join(out, "wrongpkg.apk"), "w", zipfile.ZIP_DEFLATED)
for it in z.infolist():
    b = z.read(it.filename)
    if it.filename == "AndroidManifest.xml":
        import importlib
        b = axml(12, "1.2", "com.evil.app")
    zout.writestr(it, b)
zout.close()
print("ok")
