"""Authentication common to test and production verification."""
import base64
import hashlib
import hmac
import os
import re
import threading
from functools import partial
import time

from google.auth.transport.requests import Request
from google.oauth2 import id_token

PACKAGE = "de.dokumentenpilot.app.play"
CLOCK_WINDOW_MS = 120_000
INTEGRITY_SCOPE = "https://www.googleapis.com/auth/playintegrity"
INTEGRITY_URL = "https://playintegrity.googleapis.com/v1/" + PACKAGE + ":decodeIntegrityToken"


def digest(value):
    return base64.urlsafe_b64encode(hashlib.sha256(value).digest()).rstrip(b"=").decode("ascii")


def account_binding(subject):
    """Same opaque checkout identifier across a verified account's devices."""
    return digest(f"DPPLUS-ACCOUNT1|{subject}".encode("ascii"))


def google_subject(credential, audience, fingerprint, now_ms):
    claims = id_token.verify_oauth2_token(credential, partial(Request(), timeout=5), audience, clock_skew_in_seconds=10)
    subject = claims.get("sub", "")
    if not isinstance(subject, str) or not re.fullmatch(r"[0-9]{1,255}", subject):
        raise ValueError("invalid subject")
    if claims.get("nonce") != fingerprint or abs(now_ms - claims["iat"] * 1000) > CLOCK_WINDOW_MS:
        raise ValueError("invalid credential context")
    return subject


def integrity_ok(payload, request_hash, now_ms, certificates):
    request = payload.get("requestDetails", {})
    app = payload.get("appIntegrity", {})
    device = payload.get("deviceIntegrity", {})
    account = payload.get("accountDetails", {})
    try:
        timestamp = int(request.get("timestampMillis", "0"))
        return (
            request.get("requestPackageName") == PACKAGE
            and hmac.compare_digest(request.get("requestHash", ""), request_hash)
            and abs(now_ms - timestamp) <= CLOCK_WINDOW_MS
            and app.get("appRecognitionVerdict") == "PLAY_RECOGNIZED"
            and app.get("packageName") == PACKAGE
            and bool(certificates.intersection(app.get("certificateSha256Digest", [])))
            and "MEETS_DEVICE_INTEGRITY" in device.get("deviceRecognitionVerdict", [])
            and account.get("appLicensingVerdict") == "LICENSED"
        )
    except (TypeError, ValueError):
        return False


class VerificationBudget:
    """Single-worker admission limit for upstream calls, independent of client-supplied headers."""
    def __init__(self):
        self.lock = threading.Lock()
        self.tokens = 0.0
        self.last = None

    def take(self):
        try:
            per_minute = int(os.environ.get("DP_PLUS_REQUESTS_PER_MINUTE", "30"))
            if not 1 <= per_minute <= 600:
                return False
        except ValueError:
            return False
        now = time.monotonic()
        capacity = min(5, per_minute)
        with self.lock:
            self.tokens = (capacity if self.last is None else
                           min(capacity, self.tokens + (now - self.last) * per_minute / 60))
            self.last = now
            if self.tokens < 1:
                return False
            self.tokens -= 1
            return True
