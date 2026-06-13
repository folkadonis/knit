package com.privateai.gallery.agent

import android.content.Context
import kotlinx.serialization.json.Json

object AgentCatalog {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(raw: String): List<AgentSpec> = json.decodeFromString<AgentCatalogRoot>(raw).agents

    fun loadFromAssets(context: Context): List<AgentSpec> =
        context.assets.open("agents.json").bufferedReader().use { parse(it.readText()) }
}
