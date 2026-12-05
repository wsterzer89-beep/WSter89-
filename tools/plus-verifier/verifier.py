"""Device-bound Plus issuer for an explicitly configured Play test deployment."""
import base64
import hashlib
import os
import re
import time
from urllib.parse import quote

import google.auth
from google.auth.transport.requests import AuthorizedSession
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from flask import Flask, jsonify, request

PACKAGE = "de.dokumentenpilot.app.play"
PRODUCT = "dokumentenpilot_plus_lifetime"
PLAY = "https://androidpublisher.googleapis.com/androidpublisher/v3/applications/" + PACKAGE
LEASE_MS = 72 * 60 * 60_000
app = Flask(__name__)
app.config["MAX_CONTENT_LENGTH"] = 8192


def purchase_status(purchase):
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
    if purchase.get("testPurchaseContext", {}).get("fopType") != "TEST":
        return "invalid"
    ack = purchase.get("acknowledgementState")
    if ack == "ACKNOWLEDGEMENT_STATE_PENDING":
        return "acknowledge"
    return "verified" if ack == "ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED" else "invalid"


def sign_entitlement(device_key, signing_key, now):
    peer = hashlib.sha256(device_key).hexdigest()
    payload = f"DPPLUS1|{PACKAGE}|{PRODUCT}|{peer}|{now}|{now + LEASE_MS}".encode("ascii")
    signature = signing_key.sign(payload, ec.ECDSA(hashes.SHA256()))
    return ".".join(base64.urlsafe_b64encode(part).rstrip(b"=").decode("ascii") for part in (payload, signature))


@app.post("/plus/v1/verify")
def verify():
    try:
        body = request.get_json(silent=True)
        if not isinstance(body, dict) or body.get("packageName") != PACKAGE or body.get("productId") != PRODUCT:
            return "", 400
        token = body.get("purchaseToken")
        if not isinstance(token, str) or not re.fullmatch(r"[A-Za-z0-9._~+/-]{1,2048}", token):
            return "", 400
        device = base64.b64decode(body.get("devicePublicKey"), validate=True)
        key = serialization.load_der_public_key(device)
        if not isinstance(key, ec.EllipticCurvePublicKey) or not isinstance(key.curve, ec.SECP256R1):
            return "", 400
        timestamp = body.get("timeMillis")
        if type(timestamp) is not int or abs(int(time.time() * 1000) - timestamp) > 5 * 60_000:
            return "", 400
        token_hash = base64.b64encode(hashlib.sha256(token.encode("ascii")).digest()).decode("ascii")
        proof = base64.b64decode(body.get("deviceProof"), validate=True)
        try:
            key.verify(proof, f"DPPLUS-ANFRAGE1|{timestamp}|{token_hash}".encode("ascii"),
                       ec.ECDSA(hashes.SHA256()))
        except Exception:
            return "", 400
        with open(os.environ["DP_PLUS_SIGNING_KEY_FILE"], "rb") as private:
            signing_key = serialization.load_pem_private_key(private.read(), password=None)
        if not isinstance(signing_key, ec.EllipticCurvePrivateKey) or not isinstance(signing_key.curve, ec.SECP256R1):
            return "", 503
        credentials, _ = google.auth.default(scopes=["https://www.googleapis.com/auth/androidpublisher"])
        safe_token = quote(token, safe="")
        with AuthorizedSession(credentials) as session:
            endpoint = f"{PLAY}/purchases/productsv2/tokens/{safe_token}"
            response = session.get(endpoint, timeout=5, allow_redirects=False)
            if response.status_code in (404, 410):
                return "", 410
            if response.status_code != 200:
                return "", 503
            status = purchase_status(response.json())
            if status == "acknowledge":
                session.post(f"{PLAY}/purchases/products/{PRODUCT}/tokens/{safe_token}:acknowledge",
                             json={}, timeout=5, allow_redirects=False)
                response = session.get(endpoint, timeout=5, allow_redirects=False)
                if response.status_code in (404, 410):
                    return "", 410
                if response.status_code != 200:
                    return "", 503
                status = purchase_status(response.json())
            if status == "pending":
                return "", 409
            if status == "revoked":
                return "", 410
            if status != "verified":
                return "", 403
        return jsonify(entitlement=sign_entitlement(device, signing_key, int(time.time() * 1000)))
    except (ValueError, TypeError):
        return "", 400
    except Exception:
        # Never log Play tokens, request bodies, response text or key paths.
        return "", 503
