#!/usr/bin/env python3
# Whole-file SignApk-compatible signing for recovery-flashable ZIPs.
#
# Replicates `signapk -w` output. The layout and signed region were verified
# byte-for-byte against AOSP recovery otautil/verifier.cpp (verify_file):
#   - archive comment = "signed by SignApk\0" + PKCS#7 DER + 6-byte footer
#   - footer = (2-byte signature_start) 0xff 0xff (2-byte comment_size)
#   - signature_start = len(DER) + 6 ; comment_size = 18 + len(DER) + 6
#   - signed region = file[0 : len - comment_size - 2]
#     (everything except the comment and the EOCD 2-byte comment-length field)
#   - signature = RSA PKCS#1 v1.5 over SHA-256, wrapped in PKCS#7 SignedData
#     with no signed attributes (openssl cms -noattr -md sha256).
#
# Usage: sign-zip.py <releasekey.pk8> <releasekey.x509.pem> <input.zip> <output.zip>
# Requires: python3, openssl. The .pk8 is DER PKCS#8; the .pem is the X.509 cert.
import os
import struct
import subprocess
import sys
import tempfile
import zipfile

MAGIC = b"signed by SignApk\x00"
EOCD_MAGIC = b"PK\x05\x06"


def sign(key_pk8: str, cert_pem: str, input_zip: str, output_zip: str) -> None:
    # Stage a copy and ensure the otacert entry is present (matches ROM packages).
    work = tempfile.mktemp(suffix=".zip")
    with open(input_zip, "rb") as src, open(work, "wb") as dst:
        dst.write(src.read())
    with zipfile.ZipFile(work, "a") as z:
        if "META-INF/com/android/otacert" not in z.namelist():
            z.write(cert_pem, "META-INF/com/android/otacert")

    data = open(work, "rb").read()
    eocd = data.rfind(EOCD_MAGIC)
    if eocd == -1:
        raise SystemExit("[-] Input is not a ZIP (no EOCD)")
    if struct.unpack("<H", data[eocd + 20:eocd + 22])[0] != 0:
        raise SystemExit("[-] Input ZIP already has an archive comment; refusing to re-sign")

    # Signed region: body + first 20 bytes of EOCD (comment-length field excluded).
    signed_content = data[:eocd + 20]
    content_file = tempfile.mktemp()
    der_file = tempfile.mktemp()
    with open(content_file, "wb") as f:
        f.write(signed_content)
    try:
        subprocess.run(
            ["openssl", "cms", "-sign", "-binary", "-in", content_file,
             "-signer", cert_pem, "-inkey", key_pk8, "-keyform", "DER",
             "-outform", "DER", "-out", der_file,
             "-md", "sha256", "-noattr", "-nosmimecap"],
            check=True,
        )
        der = open(der_file, "rb").read()
    finally:
        for f in (content_file, der_file, work):
            if os.path.exists(f):
                os.remove(f)

    comment_size = len(MAGIC) + len(der) + 6
    signature_start = len(der) + 6
    footer = struct.pack("<H", signature_start) + b"\xff\xff" + struct.pack("<H", comment_size)
    comment = MAGIC + der + footer

    final = bytearray(data)
    struct.pack_into("<H", final, eocd + 20, comment_size)
    final += comment
    with open(output_zip, "wb") as f:
        f.write(final)
    print(f"[+] Signed {output_zip}: {len(final)} bytes, comment {comment_size}, DER {len(der)}")


if __name__ == "__main__":
    if len(sys.argv) != 5:
        raise SystemExit(__doc__)
    sign(*sys.argv[1:5])