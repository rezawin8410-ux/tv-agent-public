#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Self-contained Android binary-XML (AXML) reader: string pool + start elements.

Stdlib only, so it runs on a CI runner with no Android SDK and no third-party deps.
Layout follows AOSP ResourceTypes.h:

  file      : ResXMLChunk (type=0x0003, headerSize=8)
  then      : ResStringPool_header (type=0x0001)  <- strings live here
  then      : ResXMLTree_node (20 bytes) + ResXMLTree_attrExt (offset 20..40)
              attribute records: 20 bytes each, starting at node+40

  python3 axml.py <apk>           # dump the manifest string pool
  python3 axml.py <apk> --names   # dump each element with its android:name etc.

Used by scripts/ci_verify.sh to prove every declared component class survived into the
compiled manifest, instead of grepping aapt2's text output (which omits pool values).
"""
import struct
import sys
import zipfile

RES_STRING_POOL = 0x0001
RES_XML_TYPE = 0x0003
RES_XML_START_ELEMENT = 0x0102
FLAG_UTF8 = 1 << 8
NO_RESOURCE = 0xFFFFFFFF


def _read_len_prefix(data, at, utf8):
    """String length prefix -> (utf16_chars, byte_len, offset_after_prefix)."""
    if utf8:
        n = data[at]; at += 1
        if n & 0x80:
            n = ((n & 0x7F) << 8) | data[at]; at += 1
        bl = data[at]; at += 1
        if bl & 0x80:
            bl = ((bl & 0x7F) << 8) | data[at]; at += 1
        return n, bl, at
    n = struct.unpack_from("<H", data, at)[0]; at += 2
    if n & 0x8000:
        n = ((n & 0x7FFF) << 16) | struct.unpack_from("<H", data, at)[0]; at += 2
    return n, n * 2, at


def _chunks(data, start=0):
    """Yield (type, header_size, size, offset) walking the chunk list from `start`."""
    off = start
    while off + 8 <= len(data):
        typ, hs, size = struct.unpack_from("<HHI", data, off)
        if size < 8 or off + size > len(data):
            return
        yield typ, hs, size, off
        off += size


def read_pool(data):
    """-> (strings, utf8, pool_chunk_end_offset).

    The file's first chunk is the RES_XML_TYPE container whose size spans the WHOLE file,
    so you must descend into it at headerSize (8) — stepping past its size would skip
    everything. The string pool is its first child.
    """
    off = 0
    pool_off = None
    end = 0
    while off + 8 <= len(data):
        typ, hs, size = struct.unpack_from("<HHI", data, off)
        if size < 8 or off + size > len(data):
            break
        if typ == RES_STRING_POOL:
            pool_off = off
            end = off + size
            break
        if typ == RES_XML_TYPE:
            off = off + (hs if hs >= 8 else 8)   # descend into the container
            continue
        break
    if pool_off is None:
        raise ValueError("no RES_STRING_POOL chunk found in AXML")
    strcount, stylecount, flags, strings_start, styles_start = struct.unpack_from("<IIIII", data, pool_off + 8)
    utf8 = bool(flags & FLAG_UTF8)
    offs = struct.unpack_from("<%dI" % strcount, data, pool_off + 28)
    # stringsStart is relative to the start of THIS chunk, so anchor it at pool_off.
    base = pool_off + strings_start
    out = []
    for o in offs:
        p = base + o
        chars, blen, p2 = _read_len_prefix(data, p, utf8)
        raw = data[p2:p2 + (blen if utf8 else chars * 2)]
        out.append(raw.decode("utf-8" if utf8 else "utf-16-le", "replace"))
    return out, utf8, end


def elements(data):
    """-> list of (element_name, {attr_name: value}) for every start-element node."""
    strings, _utf8, after_pool = read_pool(data)
    res = []

    def sval(idx):
        return strings[idx] if 0 <= idx < len(strings) else "#%d" % idx

    for typ, hs, size, off in _chunks(data, after_pool):
        if typ != RES_XML_START_ELEMENT:
            continue
        # ResXMLTree_node header is hs bytes (AOSP=20, some hand-written writers=16).
        # ResXMLTree_attrExt starts at off+hs:
        #   +0 ns | +4 name | +8 attributeSize | +10 attributeCount | +20 attributes
        ext = off + hs
        name_idx = struct.unpack_from("<I", data, ext + 4)[0]
        attr_size, attr_count = struct.unpack_from("<HH", data, ext + 8)
        attrs = {}
        base = ext + 20
        stride = attr_size if attr_size >= 20 else 20
        for i in range(attr_count):
            rec = base + stride * i
            if rec + 20 > off + size:
                break
            _ns, aname, raw = struct.unpack_from("<III", data, rec)
            asz, _res0, dtype = struct.unpack_from("<HBB", data, rec + 12)
            dval = struct.unpack_from("<I", data, rec + 16)[0]
            key = sval(aname)
            if raw != NO_RESOURCE and raw < len(strings):
                attrs[key] = strings[raw]
            elif dtype == 0x03:
                attrs[key] = sval(dval)
            elif dtype == 0x12:
                attrs[key] = bool(dval)
            elif dtype == 0x00:
                attrs[key] = None
            elif dtype in (0x01, 0x04, 0x08, 0x10, 0x11):
                attrs[key] = "0x%08x" % dval
            else:
                attrs[key] = "t%d:%d" % (dtype, dval)
        res.append((sval(name_idx), attrs))
    return res


def manifest_blob(apk_path):
    return zipfile.ZipFile(apk_path).read("AndroidManifest.xml")


def main():
    if len(sys.argv) < 2:
        print(__doc__)
        sys.exit(2)
    apk = sys.argv[1]
    data = manifest_blob(apk)
    strings, utf8, _ = read_pool(data)
    print("== %s\n   AXML %d bytes | pool %d strings | encoding %s"
          % (apk, len(data), len(strings), "UTF-8" if utf8 else "UTF-16"))
    if "--names" in sys.argv:
        for name, attrs in elements(data):
            nm = attrs.get("name")
            extra = "  name=%s" % nm if nm else ""
            print("   <%s>%s" % (name, extra))
        return
    for s in strings:
        if s.strip():
            print("   | %s" % s)


if __name__ == "__main__":
    main()
