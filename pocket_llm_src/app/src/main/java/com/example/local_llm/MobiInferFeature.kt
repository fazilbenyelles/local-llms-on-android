package com.example.local_llm

import android.content.Context
import android.os.Build

interface MobiInferFeature {
    fun createBackend(
        context: Context,
        spec: MobiInferSpec,
        modelFileResolver: ModelFileResolver,
        runtimeSettings: ModelRuntimeSettings
    ): ChatBackend

    companion object {
        private const val IMPLEMENTATION = "com.example.local_llm.MobiInferFeatureImpl"

        val instance: MobiInferFeature? by lazy {
            try {
                Class.forName(IMPLEMENTATION).getField("INSTANCE").get(null) as MobiInferFeature
            } catch (_: ClassNotFoundException) {
                null
            }
        }

        val isAvailable: Boolean get() = instance != null

        val isDeviceSupported: Boolean
            get() {
                if (
                    !isAvailable ||
                    Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                    Build.SUPPORTED_64_BIT_ABIS.firstOrNull() != "arm64-v8a"
                ) {
                    return false
                }
                val socManufacturer = Build.SOC_MANUFACTURER
                return socManufacturer.contains("Qualcomm", ignoreCase = true) ||
                    socManufacturer.equals("QTI", ignoreCase = true) ||
                    Build.HARDWARE.contains("qcom", ignoreCase = true)
            }
    }
}
