#!/usr/bin/env python3
"""Fail the build when libnarcic_vault.so cannot accept the certificate the APK is signed with.

The bound-certificate table in the shipped library must be produced from the same
keystore that signs the APK; otherwise the Vault rejects the install with CERT.
Both the table and the certificate are public data (the digest is printed by
`apksigner verify --print-certs`), so comparing them here leaks nothing.
"""
import hashlib
import sys
import zipfile

TABLE_ENTRY = 96  # tag_salt[16] cert_tag[32] unwrap_salt[16] unwrap[32]
SALT_LEN = 16
TAG_OFF = 16
TAG_LEN = 32
PACKAGE_NAME = b"com.narcic.getway"
SO_SUFFIX = "libnarcic_vault.so"


def bound_tag_present(so_bytes, cert_digest, pkg_digest):
    """True when some table entry's tag is SHA256(salt || cert || pkg)."""
    for off in range(len(so_bytes) - TABLE_ENTRY + 1):
        salt = so_bytes[off:off + SALT_LEN]
        tag = so_bytes[off + TAG_OFF:off + TAG_OFF + TAG_LEN]
        if hashlib.sha256(salt + cert_digest + pkg_digest).digest() == tag:
            return True
    return False


def main():
    if len(sys.argv) < 3:
        sys.exit("usage: verify_vault_binding.py <cert-sha256-hex> <apk>...")
    cert_hex = sys.argv[1].strip().replace(":", "").lower()
    if len(cert_hex) != 64 or any(c not in "0123456789abcdef" for c in cert_hex):
        sys.exit(f"::error::expected a 64 character SHA-256 hex digest, got {cert_hex!r}")
    cert_digest = bytes.fromhex(cert_hex)
    pkg_digest = hashlib.sha256(PACKAGE_NAME).digest()

    failures = []
    for apk in sys.argv[2:]:
        with zipfile.ZipFile(apk) as z:
            libs = [n for n in z.namelist() if n.endswith(SO_SUFFIX)]
            if not libs:
                failures.append(f"{apk}: no {SO_SUFFIX}")
                continue
            for name in libs:
                if not bound_tag_present(z.read(name), cert_digest, pkg_digest):
                    failures.append(f"{apk}: {name} is not bound to {cert_hex}")
                else:
                    print(f"ok {apk}: {name} accepts {cert_hex}")
    if failures:
        for line in failures:
            print(f"::error::{line}")
        sys.exit(1)


if __name__ == "__main__":
    main()
