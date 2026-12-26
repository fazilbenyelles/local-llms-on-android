package com.example.local_llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

class Qwen4MobiInferCatalogTest {
    private val spec = Qwen4MobiInferCatalog.spec
    private val gib = 1024L * 1024L * 1024L

    @Test
    fun textBundleContainsEveryPinnedRuntimeFileAndExactSize() {
        assertEquals(43, spec.downloadFiles.size)
        assertEquals(24_115_828_898L, spec.downloadFiles.sumOf { it.expectedBytes ?: 0L })
        assertEquals(spec.approxDownloadBytes, spec.downloadFiles.sumOf { it.expectedBytes ?: 0L })
        assertEquals("models/qwen4-les-hexagon.gguf", spec.backboneFile)
        assertEquals(40, spec.downloadFiles.count { it.localFileName.matches(Regex("experts-htp-tiled/layer_\\d{3}\\.bin")) })
        assertTrue(spec.downloadFiles.all { it.expectedSha256?.matches(Regex("[0-9a-f]{64}")) == true })
        assertTrue(spec.downloadFiles.any { it.localFileName == "experts-htp-tiled/manifest.json" })
        assertFalse(spec.downloadFiles.any { it.localFileName.startsWith("models/mmproj-") })
        val canonicalChecksums = spec.downloadFiles
            .sortedBy { it.localFileName }
            .joinToString("") { "${it.expectedSha256}  ${it.localFileName}\n" }
        val runtimeChecksumHash = MessageDigest.getInstance("SHA-256")
            .digest(canonicalChecksums.toByteArray())
            .joinToString("") { "%02x".format(it) }
        assertEquals("80d6b785a49f2c3557915de43b8a30a8350358ffac5b6d679957e28dc7f02a24", runtimeChecksumHash)
    }

    @Test
    fun qwen4DefaultsToNativeSixteenKContext() {
        assertEquals(
            ModelRuntimeSettingsLimits.MOBIINFER_DEFAULT_CONTEXT_LENGTH,
            ModelRuntimeSettingsLimits.defaultFor(spec)
        )
        assertEquals(
            ModelRuntimeSettingsLimits.MOBIINFER_CONTEXT_LENGTH,
            ModelRuntimeSettingsLimits.maxFor(spec)
        )
    }

    @Test
    fun qwen4RequiresEnoughAvailableMemoryAndNeverAllowsCpuFallback() {
        val safeResources = DeviceResourceSnapshot(
            totalMemoryBytes = 12 * gib,
            availableMemoryBytes = 8 * gib,
            lowMemory = false,
            availableStorageBytes = 32 * gib
        )
        val ready = ModelPreflightEvaluator.forLoad(spec, spec.approxDownloadBytes, safeResources)
        assertEquals(ModelPreflightKind.READY, ready.kind)
        assertFalse(ready.allowCpuFallback)
        assertNotNull(ready.estimatedWorkingSetBytes)

        val constrainedResources = safeResources.copy(availableMemoryBytes = 7 * gib)
        val blocked = ModelPreflightEvaluator.forLoad(
            spec,
            spec.approxDownloadBytes,
            constrainedResources
        )
        assertEquals(ModelPreflightKind.BLOCKED, blocked.kind)
    }
}
