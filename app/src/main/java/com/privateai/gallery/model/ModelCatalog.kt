package com.privateai.gallery.model

import android.content.Context
import kotlinx.serialization.json.Json

object ModelCatalog {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(raw: String): List<ModelSpec> = json.decodeFromString<CatalogRoot>(raw).models

    fun loadFromAssets(context: Context): List<ModelSpec> =
        context.assets.open("model_catalog.json").bufferedReader().use { parse(it.readText()) }
}
