"""Device-bound Plus issuer. The default configuration cannot issue licenses."""
import base64
import hashlib
import hmac
import os
import re
import time
from functools import lru_cache
from urllib.parse import quote

import google.auth
from google.auth.transport.requests import AuthorizedSession
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from flask import Flask, jsonify, request

from request_security import (CLOCK_WINDOW_MS, INTEGRITY_SCOPE, INTEGRITY_URL, PACKAGE,
                              VerificationBudget, account_binding, digest, google_subject, integrity_ok)

PRODUCT = "dokumentenpilot_plus_lifetime"
PLAY = "https://androidpublisher.googleapis.com/androidpublisher/v3/applications/" + PACKAGE
LEASE_MS = 72 * 60 * 60_000
app = Flask(__name__)
app.config["MAX_CONTENT_LENGTH"] = 24 * 1024
budget = VerificationBudget()


@app.get("/healthz")
def health():
    return "", 204


@app.after_request
def no_cache(response):
    response.headers["Cache-Control"] = "no-store"
    return response


def purchase_status(purchase, mode="test"):
    """Classify official Play responses without accepting unknown enum values."""
    state = purchase.get("purchaseStateContext", {}).get("purchaseState")
    if state == "CANCELLED":
        return "revoked"
    if state == "PENDING":
        return "pending"
    if state != "PURCHASED" or not purchase.get("purchaseCompletionTime"):
        return "invalid"
    items = purchase.get("productLineItem", [])
    if len(items) != 1 or items[0].get("productId") != PRODUCT:
        return "invalid"
    offer = items[0].get("productOfferDetails", {})
    refundable = offer.get("refundableQuantity")
    if type(refundable) is not int or refundable < 0:
        return "invalid"
    if refundable == 0:
        return "revoked"
    if offer.get("consumptionState") != "CONSUMPTION_STATE_YET_TO_BE_CONSUMED":
        return "invalid"
    if "rentOfferDetails" in offer or "preorderOfferDetails" in offer:
        return "invalid"
    test_context = purchase.get("testPurchaseContext")
    if mode == "test":
        if not isinstance(test_context, dict) or test_context.get("fopType") != "TEST":
            return "invalid"
    elif mode != "production" or "testPurchaseContext" in purchase:
        return "invalid"
    ack = purchase.get("acknowledgementState")
    if ack == "ACKNOWLEDGEMENT_STATE_PENDING":
        return "acknowledge"
    return "verified" if ack == "ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED" else "invalid"


def sign_entitlement(device_key, signing_key, now, mode="test"):
    peer = hashlib.sha256(device_key).hexdigest()
    version = "DPPLUS-TEST1" if mode == "test" else "DPPLUS1"
    payload = f"{version}|{PACKAGE}|{PRODUCT}|{peer}|{now}|{now + LEASE_MS}".encode("ascii")
    signature = signing_key.sign(payload, ec.ECDSA(hashes.SHA256()))
    return ".".join(base64.urlsafe_b64encode(part).rstrip(b"=").decode("ascii") for part in (payload, signature))


@lru_cache(maxsize=1)
def signing_key_from_file(path):
    with open(path, "rb") as private:
        key = serialization.load_pem_private_key(private.read(), password=None)
    if not isinstance(key, ec.EllipticCurvePrivateKey) or not isinstance(key.curve, ec.SECP256R1):
        raise RuntimeError("unusable signing key")
    return key


@app.post("/plus/v1/verify")
def verify():
    try:
        mode = os.environ.get("DP_PLUS_MODE", "test")
        if mode not in ("test", "production") or (
            mode == "production" and os.environ.get("DP_PLUS_ENABLE_PRODUCTION") != "true"
        ):
            return "", 503
        audience = os.environ.get("DP_PLUS_GOOGLE_CLIENT_ID", "")
        certificates = set(os.environ.get("DP_PLUS_PLAY_CERTS", "").split())
        if not audience or not certificates:
            return "", 503
        body = request.get_json(silent=True)
        if not isinstance(body, dict) or body.get("packageName") != PACKAGE or body.get("productId") != PRODUCT:
            return "", 400
        token = body.get("purchaseToken")
        if not isinstance(token, str) or not re.fullmatch(r"[A-Za-z0-9._~+/-]{1,2048}", token):
            return "", 400
        if set(body) != {"packageName", "productId", "purchaseToken", "devicePublicKey",
                         "timeMillis", "deviceProof", "googleIdToken", "integrityToken"}:
            return "", 400
        identity = body.get("googleIdToken")
        integrity = body.get("integrityToken")
        if not all(isinstance(value, str) and 1 <= len(value) <= limit
                   for value, limit in ((identity, 4096), (integrity, 16384))):
            return "", 400
        device = base64.b64decode(body.get("devicePublicKey"), validate=True)
        key = serialization.load_der_public_key(device)
        if not isinstance(key, ec.EllipticCurvePublicKey) or not isinstance(key.curve, ec.SECP256R1):
            return "", 400
        timestamp = body.get("timeMillis")
        now_ms = int(time.time() * 1000)
        if type(timestamp) is not int or abs(now_ms - timestamp) > CLOCK_WINDOW_MS:
            return "", 400
        token_hash = base64.b64encode(hashlib.sha256(token.encode("ascii")).digest()).decode("ascii")
        proof = base64.b64decode(body.get("deviceProof"), validate=True)
        try:
            key.verify(proof, f"DPPLUS-ANFRAGE1|{timestamp}|{token_hash}".encode("ascii"),
                       ec.ECDSA(hashes.SHA256()))
        except Exception:
            return "", 400
        if not budget.take():
            return "", 429
        fingerprint = hashlib.sha256(device).hexdigest()
        try:
            owner = account_binding(google_subject(identity, audience, fingerprint, now_ms))
        except ValueError:
            return "", 403
        request_hash = digest(
            f"DPPLUS-INTEGRITY1|{PACKAGE}|{PRODUCT}|{timestamp}|{digest(token.encode('ascii'))}|"
            f"{fingerprint}|{digest(identity.encode('ascii'))}".encode("ascii")
        )
        integrity_credentials, _ = google.auth.default(scopes=[INTEGRITY_SCOPE])
        with AuthorizedSession(integrity_credentials) as session:
            verdict = session.post(INTEGRITY_URL, json={"integrity_token": integrity}, timeout=5,
                                   allow_redirects=False)
            if verdict.status_code != 200:
                return "", 403 if verdict.status_code == 400 else 503
            if not integrity_ok(verdict.json().get("tokenPayloadExternal", {}), request_hash, now_ms, certificates):
                return "", 403
        signing_key = signing_key_from_file(os.environ["DP_PLUS_SIGNING_KEY_FILE"])
        credentials, _ = google.auth.default(scopes=["https://www.googleapis.com/auth/androidpublisher"])
        safe_token = quote(token, safe="")
        with AuthorizedSession(credentials) as session:
            endpoint = f"{PLAY}/purchases/productsv2/tokens/{safe_token}"
            response = session.get(endpoint, timeout=5, allow_redirects=False)
            if response.status_code in (404, 410):
                return "", 410
            if response.status_code != 200:
                return "", 503
            purchase = response.json()
            if not hmac.compare_digest(purchase.get("obfuscatedExternalAccountId", ""), owner):
                return "", 403
            if digest(token.encode("ascii")) in os.environ.get("DP_PLUS_REVOKED_TOKEN_DIGESTS", "").split():
                return "", 410
            status = purchase_status(purchase, mode)
            if status == "acknowledge":
                session.post(f"{PLAY}/purchases/products/{PRODUCT}/tokens/{safe_token}:acknowledge",
                             json={}, timeout=5, allow_redirects=False)
                response = session.get(endpoint, timeout=5, allow_redirects=False)
                if response.status_code in (404, 410):
                    return "", 410
                if response.status_code != 200:
                    return "", 503
                purchase = response.json()
                if not hmac.compare_digest(purchase.get("obfuscatedExternalAccountId", ""), owner):
                    return "", 403
                status = purchase_status(purchase, mode)
            if status == "pending":
                return "", 409
            if status == "revoked":
                return "", 410
            if status != "verified":
                return "", 403
        return jsonify(entitlement=sign_entitlement(device, signing_key, int(time.time() * 1000), mode))
    except (ValueError, TypeError):
        return "", 400
    except Exception:
        # Never log Play tokens, request bodies, response text or key paths.
        return "", 503
