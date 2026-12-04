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
