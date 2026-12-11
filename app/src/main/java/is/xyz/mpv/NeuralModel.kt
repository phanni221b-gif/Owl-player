package `is`.xyz.mpv

import java.security.MessageDigest

internal data class NeuralModel(val key: String, val label: String, val file: String, val sha256: String) {
    fun verifies(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it) } == sha256
    val art get() = key.startsWith("artcnn")
    /** Short user-facing name of an AI Max model other than the default, for the on-screen badge. */
    val badgeName: String? get() = when (key) { ARTCNN_DN -> "ArtCNN 부드럽게"; ARTCNN_DS -> "ArtCNN 선명"; else -> null }
    /** Only the reconstruction pass of exactly this model counts; anything else stays unconfirmed. */
    fun matches(pass: RenderPassSummary) = when {
        art -> pass.art && !pass.neural8 && !pass.neural16
        key == FSRCNNX_16 -> pass.neural16 && !pass.neural8 && !pass.art
        else -> pass.neural8 && !pass.neural16 && !pass.art
    }
    companion object {
        const val FSRCNNX_8 = "fsrcnnx8"
        const val FSRCNNX_16 = "fsrcnnx16"
        const val ARTCNN_DN = "artcnn_dn"
        const val ARTCNN_DS = "artcnn_ds"
        val neural = NeuralModel(FSRCNNX_8, "FSRCNNX x2 8 channels", "Owl-FSRCNNX-8.glsl", "c0530c2a426f5e1592d9896442ddc4884f64fda2c88e1ade6179490149aaba80")
        val aiMax = NeuralModel(FSRCNNX_16, "FSRCNNX x2 16 channels", "Owl-FSRCNNX-16.glsl", "0ed32b2da4897ea9eadf8f2e98f6993037792c9862cdb99b23417786f121031d")
        val artDn = NeuralModel(ARTCNN_DN, "ArtCNN C4F16 DN", "Owl-ArtCNN-C4F16-DN.glsl", "4cc13b2920617912c8712c8d21eb32f1ba3ce80742cc19af6001d92fb634afa7")
        val artDs = NeuralModel(ARTCNN_DS, "ArtCNN C4F16 DS", "Owl-ArtCNN-C4F16-DS.glsl", "ba2efd12b0098605e92c202a5123f97e97751454d6444743b99bde34d5641d26")
        val aiMaxChoices = listOf(aiMax, artDn, artDs)
        fun aiMaxModel(key: String?) = aiMaxChoices.firstOrNull { it.key == key } ?: aiMax
        fun forMode(mode: QualityMode, aiMaxKey: String? = null) = if (mode == QualityMode.AI_MAX) aiMaxModel(aiMaxKey) else neural
    }
}

internal data class RenderPassSummary(val neural8: Boolean, val neural16: Boolean, val passes: Int, val averageNs: Long,
    val art: Boolean = false) {
    companion object {
        fun parse(value: String?): RenderPassSummary? {
            val fields = value?.split(',')?.mapNotNull { part ->
                val pair = part.split('='); if (pair.size == 2) pair[0] to pair[1].toLongOrNull() else null
            }?.toMap() ?: return null
            return RenderPassSummary(fields["n8"] == 1L, fields["n16"] == 1L,
                fields["passes"]?.toInt() ?: return null, fields["avg_ns"] ?: return null, fields["art"] == 1L)
        }
    }
}
