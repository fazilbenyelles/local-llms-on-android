package com.example.local_llm

import java.io.File
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.json.JSONObject

class ModelDownloadManifestTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun persistsSha256VerificationWithFileIdentity() {
        val model = File(temporaryFolder.root, "model.gguf").apply { writeText("known model bytes") }
        val checksum = MessageDigest.getInstance("SHA-256")
            .digest(model.readBytes())
            .joinToString("") { "%02x".format(it) }
        val manifest = ModelDownloadManifest(temporaryFolder.root)

        manifest.record(model.name, model.length(), checksum.uppercase(), model.lastModified())

        assertEquals(model.length(), manifest.expectedLength(model.name))
        assertTrue(manifest.hasVerifiedSha256(model.name, model, checksum))
        assertFalse(manifest.hasVerifiedSha256(model.name, model, "0".repeat(64)))
        assertTrue(model.setLastModified(model.lastModified() + 10_000L))
        assertFalse(manifest.hasVerifiedSha256(model.name, model, checksum))
    }

    @Test
    fun readsLegacyLengthOnlyManifestEntries() {
        File(temporaryFolder.root, "download_manifest.json")
            .writeText(JSONObject().put("model.gguf", 1234L).toString())

        assertEquals(1234L, ModelDownloadManifest(temporaryFolder.root).expectedLength("model.gguf"))
    }
}
