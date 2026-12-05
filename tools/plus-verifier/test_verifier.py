import base64
import hashlib
import unittest

from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec

from verifier import PRODUCT, LEASE_MS, purchase_status, sign_entitlement


class VerifierTest(unittest.TestCase):
    def purchase(self, state="PURCHASED", ack="ACKNOWLEDGEMENT_STATE_PENDING"):
        return {
            "purchaseStateContext": {"purchaseState": state},
            "purchaseCompletionTime": "2026-01-01T00:00:00Z",
            "testPurchaseContext": {"fopType": "TEST"},
            "acknowledgementState": ack,
            "productLineItem": [{"productId": PRODUCT, "productOfferDetails": {
                "consumptionState": "CONSUMPTION_STATE_YET_TO_BE_CONSUMED", "refundableQuantity": 1}}],
        }

    def test_only_confirmed_acknowledged_unconsumed_test_purchases_are_granted(self):
        for state, expected in (("PENDING", "pending"), ("CANCELLED", "revoked"), ("UNKNOWN", "invalid")):
            self.assertEqual(purchase_status(self.purchase(state)), expected)
        self.assertEqual(purchase_status(self.purchase()), "acknowledge")
        verified = self.purchase(ack="ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED")
        self.assertEqual(purchase_status(verified), "verified")
        details = verified["productLineItem"][0]["productOfferDetails"]
        details["refundableQuantity"] = 0
        self.assertEqual(purchase_status(verified), "revoked")
        details["refundableQuantity"] = 1
        details["consumptionState"] = "CONSUMPTION_STATE_CONSUMED"
        self.assertEqual(purchase_status(verified), "invalid")
        details["consumptionState"] = "CONSUMPTION_STATE_YET_TO_BE_CONSUMED"
        verified.pop("testPurchaseContext")
        self.assertEqual(purchase_status(verified), "invalid")
        verified["testPurchaseContext"] = {"fopType": "TEST"}
        verified["productLineItem"][0]["productId"] = "wrong"
        self.assertEqual(purchase_status(verified), "invalid")

    def test_signature_binds_device_and_deadline(self):
        issuer = ec.generate_private_key(ec.SECP256R1())
        device = ec.generate_private_key(ec.SECP256R1()).public_key().public_bytes(
            serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo)
        now = 123456
        payload, signature = [base64.urlsafe_b64decode(part + "=" * (-len(part) % 4))
                              for part in sign_entitlement(device, issuer, now).split(".")]
        issuer.public_key().verify(signature, payload, ec.ECDSA(hashes.SHA256()))
        self.assertEqual(payload.decode("ascii").split("|")[-3:],
                         [hashlib.sha256(device).hexdigest(), str(now), str(now + LEASE_MS)])

    def test_refund_quantity_requires_authoritative_value(self):
        purchase = self.purchase(ack="ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED")
        details = purchase["productLineItem"][0]["productOfferDetails"]
        for value in (None, True, "1", -1):
            with self.subTest(value=value):
                details["refundableQuantity"] = value
                self.assertEqual(purchase_status(purchase), "invalid")
        del details["refundableQuantity"]
        self.assertEqual(purchase_status(purchase), "invalid")

    def test_confirmation_race_and_network_failure_through_https_endpoint(self):
        import os
        import tempfile
        import time
        from unittest.mock import Mock, patch

        from verifier import PACKAGE, app

        device = ec.generate_private_key(ec.SECP256R1())
        issuer = ec.generate_private_key(ec.SECP256R1())
        token = "synthetic-purchase-token"
        now = int(time.time() * 1000)
        digest = base64.b64encode(hashlib.sha256(token.encode()).digest()).decode()
        proof = device.sign(f"DPPLUS-ANFRAGE1|{now}|{digest}".encode(), ec.ECDSA(hashes.SHA256()))
        request = dict(
            packageName=PACKAGE, productId=PRODUCT, purchaseToken=token, timeMillis=now,
            deviceProof=base64.b64encode(proof).decode(),
            devicePublicKey=base64.b64encode(device.public_key().public_bytes(
                serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo)).decode(),
        )

        def response(status, data=None):
            return Mock(status_code=status, **{"json.return_value": data})

        with tempfile.NamedTemporaryFile() as key:
            key.write(issuer.private_bytes(
                serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8, serialization.NoEncryption()))
            key.flush()
            with (patch.dict(os.environ, {"DP_PLUS_SIGNING_KEY_FILE": key.name}),
                    patch("verifier.google.auth.default", return_value=(object(), None)),
                    patch("verifier.AuthorizedSession") as transport):
                session = transport.return_value.__enter__.return_value
                client = app.test_client()
                invalid = client.post("/plus/v1/verify", json=dict(request, deviceProof="AA=="))
                self.assertEqual(invalid.status_code, 400)
                transport.assert_not_called()
                for second, expected in (
                    (response(200, self.purchase(ack="ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED")), 200),
                    (response(200, self.purchase(state="CANCELLED")), 410),
                    (response(404), 410),
                    (response(503), 503),
                ):
                    with self.subTest(http=expected):
                        session.get.side_effect = [response(200, self.purchase()), second]
                        session.post.reset_mock()
                        output = client.post("/plus/v1/verify", json=request)
                        self.assertEqual(output.status_code, expected)
                        session.post.assert_called_once()
                        if expected == 200:
                            self.assertIn("entitlement", output.json)
                        else:
                            self.assertFalse(output.data)
