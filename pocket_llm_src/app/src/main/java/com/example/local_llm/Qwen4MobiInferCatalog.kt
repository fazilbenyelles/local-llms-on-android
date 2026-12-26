package com.example.local_llm

internal object Qwen4MobiInferCatalog {
    private const val REPOSITORY =
        "https://www.modelscope.cn/models/fengerhu1/Qwen4-35B-A3B-gguf-hexagon-q2k/resolve/master"
    private const val BACKBONE = "models/qwen4-les-hexagon.gguf"
    private const val DRAFT = "models/Qwen4-35B-A3B-Dflash2-Q4_0.gguf"
    private const val EXPERT_MANIFEST = "experts-htp-tiled/manifest.json"
    private const val BACKBONE_BYTES = 13_217_573_408L
    private const val DRAFT_BYTES = 328_298_720L
    private const val EXPERT_MANIFEST_BYTES = 310_690L
    private const val EXPERT_BYTES = 264_241_152L
    private const val TOTAL_BYTES = 24_115_828_898L

    private val expertSha256 = listOf(
        "dad6010cc9f037c45f2e9a3c2dc7d4fa7990f5f94a501cb293b7b8da191d9007",
        "eb6d530d60535f4862173d0c28e2402b6d8a3b3459772dcf4ef0ef9b5b9c24b4",
        "7575ea507e6038f907a41bab6656bbc0553d8f52817a438e3e1963811a65ae69",
        "0f39463b0c10dfdaa9b5e5e25f592b8bcc001e5b8153c37a86223bfbfa1a7195",
        "fb1e18be603f0c55038311e36500f28998dcfd2567fe20229fceaa487a6f10d6",
        "2f07afd613c0140023f8ea8ed69a1f01f1b445b9ba0c35409a58ba9f037f2bcb",
        "d28930c0e7b0864fcd41c3f84b97d7496b47893d26739fabd5d5e670e71503f6",
        "9cabd1b6a5d3cc4ccbc930959ec6293064c8577db1ed4194b2eca5594316bba3",
        "4b866b9fcdb4874e39e600f164f0af3214a4d6b7d7d6f9a4c70f55fd3a42272b",
        "36f176f940804a87d8607e48e5b243f445864d5fc429d29006b507c51019346b",
        "dd6ab7041e573a150268aac3d9e6e4f5dd1597ba6071d7718d725859fc74a922",
        "c95ff65b815de63e51ac20ecd8e6000392c76d3ea911e4b24e45ad5d36f6be4b",
        "ee25630d7a1e8f238180b9ac73a2d7717ea95cb17efd46a092be759dd6d2805b",
        "ff10db5ba95143cd84491ec62dab463f70c73d423287f78ffde831dd957f94b2",
        "10f9f54d2a37d8acb149aa1aa0d62e63e27430341ea20dd5f7212047e0ef2a32",
        "9ae00c1847092f78c06cc00f869197e424b32d97f223166cff7a49cab4eb838e",
        "0428ea6a59f0ecb7e6a7c03aaf1c10fffbf451115d802e6e5385286a7eed94a7",
        "931f545f00b28361e8d766077be1e5df1af32dab6afb9303970396dee84bf7b8",
        "0b5e7aa644149bce9cb5422733533099f5a8ba4fb5116972718b298f22d4e601",
        "a4e322ebc8463ed8bdfb16d5463758434acecad08e54d82a627ccdfe6afb34e3",
        "a6954fbd44c378226f2690dd9f32bf281a8f478cba885610b1c778b92207aa8c",
        "9fe53fab6d72ee48e9a9b19788d82493c7392abd6cb06a61bc0bd99deab23ee0",
        "fd322d130e88d386a9041168638f059ea3e5be9083a77bd82e9f806f2d1c04cc",
        "ffbb0d5f2ad305259a4c177ec681c5cb1553fabb3ff05344b61d951278a6291c",
        "111106982158e3094fd510f862c3bcaf91819b739cd3e6cf265cc2c595eff680",
        "fd5556d68b4772ce439730d16d7247a913f5d44c692ce855be7adb34d3c10d52",
        "3922a0e3b4be9c2234949ca67be7a5ff33680585e31eefdb3a25da96f357ed71",
        "d2ac2efa0ff6105e36ca36bf715924af885ca634cc28eb3fa9e04b1e308de993",
        "4bf7bfd3f9bb9b32647adc5972a60ee0e01149738763bf179abf605468f6c38c",
        "15a490c017d4cd520d0683309494537adf12e61c1e162666ad010dabc0910437",
        "82925125deba1db4b5872687fb0caa67d53fcb49ef36f7209caed8c8f3816417",
        "e5319db3ceb31ae924db8f1fededf02e4f3eb0d1b07a0cb8fdf2a7641e3109e2",
        "c3655ce4f7a7c9ec1ebf12b67512d44f85fd1bcf1c189bddc7af83518782fa73",
        "e5b3865dfdefe42f143ea7a7b6dbba97c7beb34ff3829e7979205e603ccf486b",
        "be034fe4ca80b8bb0aadf54a199df93b820984c5de6f5c076280190053f2ad7e",
        "0d8b42b9853a61aec48308db2a8adc8b024a21d6e3802585cfdfb79b324693dc",
        "2cf0b9b0b5efae6f16c0820e8de55093809e2da5419d8e3e0bdceedb35f795d6",
        "a756683bba67d2bf87e7e66c11a1097b27f6cd035b7b793ace38aed7206aeb4d",
        "15f594b7d73892b1d2f55555afe395b3a927949c3eb29988946a22b5eee14123",
        "7ae30df48679699bab6d969e77f67aa539c70391924ae9117feec895bcbd574b"
    )

    val spec = MobiInferSpec(
        modelName = "qwen4-35b-a3b-hexagon-q2k",
        displayNameOverride = "Qwen4 35B-A3B Q2_K (Hexagon)",
        backboneFile = BACKBONE,
        expertsDirectory = "experts-htp-tiled",
        defaultSystemInstruction =
            "You are Qwen, created by Alibaba Cloud. You are a helpful assistant. Answer clearly and accurately.",
        downloadSizeLabel = "24.1 GB",
        recommendationLabel =
            "Requires an ARM64 Snapdragon device with Hexagon HTP and at least 8 GB RAM; 12 GB is recommended. Text-only model.",
        estimatedDownloadBytes = TOTAL_BYTES,
        downloadArtifacts = buildList {
            add(
                ModelDownloadFile(
                    localFileName = BACKBONE,
                    downloadUrl = "$REPOSITORY/$BACKBONE",
                    expectedBytes = BACKBONE_BYTES,
                    expectedSha256 = "b059f11231bc003e677a3c4b18ce20c4330a68ea11cabe5cd5acf25a25760b39"
                )
            )
            add(
                ModelDownloadFile(
                    localFileName = DRAFT,
                    downloadUrl = "$REPOSITORY/$DRAFT",
                    expectedBytes = DRAFT_BYTES,
                    expectedSha256 = "ba43e1c6c960162b23119a2f2d05908bac73a9893eaf15af233469685d2a7fe3"
                )
            )
            add(
                ModelDownloadFile(
                    localFileName = EXPERT_MANIFEST,
                    downloadUrl = "$REPOSITORY/$EXPERT_MANIFEST",
                    expectedBytes = EXPERT_MANIFEST_BYTES,
                    expectedSha256 = "e41abfb3c50fdf45eb394b52417fcfcd7144756aed28b46634fc9f25aed06bea"
                )
            )
            expertSha256.forEachIndexed { index, sha256 ->
                val fileName = "experts-htp-tiled/layer_${index.toString().padStart(3, '0')}.bin"
                add(
                    ModelDownloadFile(
                        localFileName = fileName,
                        downloadUrl = "$REPOSITORY/$fileName",
                        expectedBytes = EXPERT_BYTES,
                        expectedSha256 = sha256
                    )
                )
            }
        }.also { files ->
            require(expertSha256.size == 40)
            require(files.size == 43)
            require(files.sumOf { it.expectedBytes ?: 0L } == TOTAL_BYTES)
        }
    )
}
