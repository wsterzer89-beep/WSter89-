package de.dokumentenpilot.app

/** Grants are issued only for a single camera output. PDF preview grants use a separate provider. */
class KameraDateiProvider : androidx.core.content.FileProvider()
