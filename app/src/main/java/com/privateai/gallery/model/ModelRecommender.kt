package com.privateai.gallery.model

object ModelRecommender {
    /** Picks the largest model whose minRamGb fits the device, conservatively.
     *  totalRamBytes is approximate, so we never recommend above the device's reported RAM.
     *  Falls back to the smallest model if nothing fits. */
    fun recommend(catalog: List<ModelSpec>, totalRamBytes: Long): ModelSpec {
        require(catalog.isNotEmpty()) { "catalog must not be empty" }
        val ramGb = totalRamBytes / 1_000_000_000.0
        return catalog.filter { it.minRamGb <= ramGb }.maxByOrNull { it.parametersB }
            ?: catalog.minByOrNull { it.parametersB }!!
    }
}
