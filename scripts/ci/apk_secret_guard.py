"""Fail closed on obvious embedded credential files or concrete token shapes; never log matched bytes."""
from pathlib import PurePosixPath
import re
from zipfile import ZipFile

# Patterns require actual payload, not harmless key-type or prefix strings embedded in libraries.
_PRIVATE = re.compile(rb"-----BEGIN (?:[A-Z0-9 ]+ )?PRIVATE KEY-----[ \t]*(?:\r?\n)[A-Za-z0-9+/=]{48,}")
_TOKENS = re.compile(rb"(?<![A-Za-z0-9_-])(?:gh[pousr]_[A-Za-z0-9]{36,255}|github_pat_[A-Za-z0-9_]{50,255}|sk-ant-api[0-9]{2}-[A-Za-z0-9_-]{50,250}|sk-proj-[A-Za-z0-9_-]{64,250})(?![A-Za-z0-9_-])")
_BANNED = {".npmrc", ".netrc", "credentials.json", "service-account.json", "id_rsa", "id_ed25519", ".env"}


def verify_no_obvious_secrets(archive: ZipFile) -> None:
    for member in archive.infolist():
        if member.is_dir():
            continue
        leaf = PurePosixPath(member.filename).name.lower()
        if leaf in _BANNED or leaf.startswith(".env.") or leaf.endswith((".jks", ".keystore", ".p12", ".pfx", ".key")):
            raise ValueError("credential-like file present in APK (contents withheld)")
        with archive.open(member) as f:
            carry = b""
            while block := f.read(1024 * 1024):
                chunk = carry + block
                if _PRIVATE.search(chunk) or _TOKENS.search(chunk):
                    raise ValueError("credential-shaped content detected in APK (value withheld)")
                carry = chunk[-1024:]
