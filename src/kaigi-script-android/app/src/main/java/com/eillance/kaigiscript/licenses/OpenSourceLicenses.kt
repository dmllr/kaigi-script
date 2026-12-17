package com.eillance.kaigiscript.licenses

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

data class LicenseEntry(
    val name: String,
    val version: String,
    val license: String,
    val url: String,
    val file: String,
    val note: String,
)

data class LicenseSection(
    val id: String,
    val title: String,
    val entries: List<LicenseEntry>,
)

data class LicenseIndex(
    val sourceNotice: String,
    val sections: List<LicenseSection>,
)

object OpenSourceLicenses {
    private val json = Json { ignoreUnknownKeys = true }

    fun load(context: Context): LicenseIndex {
        val raw = context.assets.open("licenses/index.json").bufferedReader().use { it.readText() }
        val dto = json.decodeFromString<IndexDto>(raw)
        val grouped = dto.components.groupBy { it.section }
        return LicenseIndex(
            sourceNotice = dto.sourceNotice,
            sections = dto.sections.map { sec ->
                LicenseSection(
                    id = sec.id,
                    title = sec.title,
                    entries = grouped[sec.id].orEmpty().map { c ->
                        LicenseEntry(c.name, c.version, c.license, c.url, c.file, c.note)
                    },
                )
            },
        )
    }

    fun text(context: Context, entry: LicenseEntry): String =
        context.assets.open("licenses/${entry.file}").bufferedReader().use { it.readText() }

    @Serializable
    private data class IndexDto(
        val sourceNotice: String,
        val sections: List<SectionDto>,
        val components: List<ComponentDto>,
    )

    @Serializable
    private data class SectionDto(val id: String, val title: String)

    @Serializable
    private data class ComponentDto(
        val name: String,
        val version: String = "",
        val license: String,
        val url: String,
        val file: String,
        val section: String,
        val note: String = "",
    )
}
