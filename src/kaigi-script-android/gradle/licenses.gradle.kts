// Open-source license notices displayed in Settings -> About -> Open-source licenses.
//
//   ./gradlew :app:updateLicenses   regenerates app/src/main/assets/licenses/
//   ./gradlew :app:verifyLicenses   runs in :app:check; fails if notices drift from this registry

import groovy.json.JsonOutput

enum class LicenseSection(val title: String) {
    NATIVE("Speech & translation engines (native C/C++ code)"),
    APP("App libraries (Kotlin & Android)"),
    MODELS("Downloadable models (fetched on demand from publishers, not bundled)"),
}

data class LicenseComponent(
    val name: String,
    val version: String,
    val license: String,
    val url: String,
    val file: String,
    val section: LicenseSection,
    val note: String = "",
)

val assetsDir: File = projectDir.resolve("src/main/assets/licenses")
val ortVersion: String = Regex("""onnxruntime\s*=\s*"([^"]+)"""")
    .find(rootDir.resolve("gradle/libs.versions.toml").readText())!!.groupValues[1]

val apache2Text = """
    Apache License, Version 2.0 (January 2004)
    http://www.apache.org/licenses/LICENSE-2.0

    Licensed under the Apache License, Version 2.0 (the "License");
    you may not use this file except in compliance with the License.
    You may obtain a copy of the License at

        http://www.apache.org/licenses/LICENSE-2.0

    Unless required by applicable law or agreed to in writing, software
    distributed under the License is distributed on an "AS IS" BASIS,
    WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
    See the License for the specific language governing permissions and
    limitations under the License.
""".trimIndent() + "\n"

val mitText = """
    MIT License

    Permission is hereby granted, free of charge, to any person obtaining a copy
    of this software and associated documentation files (the "Software"), to deal
    in the Software without restriction, including without limitation the rights
    to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
    copies of the Software, and to permit persons to whom the Software is
    furnished to do so, subject to the following conditions:

    The above copyright notice and this permission notice shall be included in all
    copies or substantial portions of the Software.

    THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
    IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
    FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
    AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
    LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
    OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
    SOFTWARE.
""".trimIndent() + "\n"

val bsd3Text = """
    BSD 3-Clause License

    Redistribution and use in source and binary forms, with or without
    modification, are permitted provided that the following conditions are met:

    1. Redistributions of source code must retain the above copyright notice,
       this list of conditions and the following disclaimer.
    2. Redistributions in binary form must reproduce the above copyright notice,
       this list of conditions and the following disclaimer in the documentation
       and/or other materials provided with the distribution.
    3. Neither the name of the copyright holder nor the names of its contributors
       may be used to endorse or promote products derived from this software
       without specific prior written permission.

    THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
    AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
    IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE
    ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE
    LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR
    CONSEQUENTIAL DAMAGES.
""".trimIndent() + "\n"

val mpl2Text = """
    Mozilla Public License Version 2.0
    https://www.mozilla.org/en-US/MPL/2.0/

    This Source Code Form is subject to the terms of the Mozilla Public
    License, v. 2.0. If a copy of the MPL was not distributed with this
    file, You can obtain one at https://mozilla.org/MPL/2.0/.

    Eigen (bundled unmodified in sherpa-onnx and ONNX Runtime) source code:
    https://gitlab.com/libeigen/eigen
""".trimIndent() + "\n"

val ccBy4Text = """
    Creative Commons Attribution 4.0 International (CC BY 4.0)
    https://creativecommons.org/licenses/by/4.0/legalcode

    You are free to share and adapt the material for any purpose, even
    commercially, provided appropriate credit is given, a link to the license is
    provided, and any changes made are indicated.

    Models covered under CC BY 4.0 (NVIDIA Parakeet 0.6B Japanese, NVIDIA
    TitaNet-Small, OPUS-MT en-de / ru-en) are downloaded directly from their
    publishers on demand and are not bundled inside this APK.
""".trimIndent() + "\n"

val funAsrText = """
    FunASR / SenseVoice Model License
    https://github.com/FunAudioLLM/SenseVoice/blob/main/MODEL_LICENSE

    SenseVoice Small is developed by Alibaba Group (FunAudioLLM). The model
    weights are downloaded directly on demand from the k2-fsa/sherpa-onnx
    release mirror and are not bundled inside this APK.
""".trimIndent() + "\n"

val licenseTexts = mapOf(
    "apache-2.0.txt" to apache2Text,
    "mit.txt" to mitText,
    "bsd-3-clause.txt" to bsd3Text,
    "mpl-2.0.txt" to mpl2Text,
    "cc-by-4.0.txt" to ccBy4Text,
    "funasr-model-license.txt" to funAsrText,
)

val licenseComponents = listOf(
    // Native C/C++ engines
    LicenseComponent("sherpa-onnx (k2-fsa)", "v1.13.8", "Apache-2.0", "https://github.com/k2-fsa/sherpa-onnx", "apache-2.0.txt", LicenseSection.NATIVE, "On-device speech recognition, VAD, speech enhancement, and speaker embeddings."),
    LicenseComponent("ONNX Runtime (Microsoft)", ortVersion, "MIT", "https://github.com/microsoft/onnxruntime", "mit.txt", LicenseSection.NATIVE, "Single shared neural inference runtime; telemetry initializer stripped from app manifest."),
    LicenseComponent("SentencePiece (Google)", "v0.2.1", "Apache-2.0", "https://github.com/google/sentencepiece", "apache-2.0.txt", LicenseSection.NATIVE, "Subword tokenizer for OPUS-MT and M2M100 translation models."),
    LicenseComponent("kaldi-native-fbank / kaldi-decoder / kaldifst / OpenFST", "pinned", "Apache-2.0", "https://github.com/csukuangfj/kaldi-native-fbank", "apache-2.0.txt", LicenseSection.NATIVE),
    LicenseComponent("KissFFT", "pinned", "BSD-3-Clause", "https://github.com/mborgerding/kissfft", "bsd-3-clause.txt", LicenseSection.NATIVE),
    LicenseComponent("nlohmann/json", "v3.12.0", "MIT", "https://github.com/nlohmann/json", "mit.txt", LicenseSection.NATIVE),
    LicenseComponent("Eigen", "5.0.1", "MPL-2.0", "https://gitlab.com/libeigen/eigen", "mpl-2.0.txt", LicenseSection.NATIVE, "Unmodified linear algebra library used by sherpa-onnx and ONNX Runtime."),

    // Kotlin & Android libraries
    LicenseComponent("AndroidX, Jetpack Compose, Material 3, Room", "2026.09.00", "Apache-2.0", "https://developer.android.com/jetpack/androidx", "apache-2.0.txt", LicenseSection.APP),
    LicenseComponent("Kotlin, kotlinx.coroutines, kotlinx.serialization", "2.4.21", "Apache-2.0", "https://kotlinlang.org", "apache-2.0.txt", LicenseSection.APP),
    LicenseComponent("Ktor Client & OkHttp", "3.6.0", "Apache-2.0", "https://ktor.io", "apache-2.0.txt", LicenseSection.APP, "Used solely for SHA-256 verified model downloads."),
    LicenseComponent("Apache Commons Compress", "1.28.0", "Apache-2.0", "https://commons.apache.org/proper/commons-compress/", "apache-2.0.txt", LicenseSection.APP, "Streaming tar.bz2 extraction for model packages."),

    // Downloadable models
    LicenseComponent("Silero VAD v4", "v4", "MIT", "https://github.com/snakers4/silero-vad", "mit.txt", LicenseSection.MODELS, "Voice activity detection."),
    LicenseComponent("GTCRN & DPDFNet-2 Speech Enhancement", "simple / v2", "MIT", "https://github.com/k2-fsa/sherpa-onnx", "mit.txt", LicenseSection.MODELS, "Neural noise suppressors."),
    LicenseComponent("3D-Speaker CAM++ & ERes2NetV2", "16k", "Apache-2.0", "https://github.com/modelscope/3D-Speaker", "apache-2.0.txt", LicenseSection.MODELS, "Speaker voice embedding models."),
    LicenseComponent("NVIDIA Parakeet 0.6B JA & TitaNet-Small", "0.6B / small", "CC-BY-4.0", "https://huggingface.co/nvidia", "cc-by-4.0.txt", LicenseSection.MODELS, "Japanese speech recognition and lightweight speaker embeddings."),
    LicenseComponent("SenseVoice Small", "2024-07-17", "FunASR Model License", "https://github.com/FunAudioLLM/SenseVoice", "funasr-model-license.txt", LicenseSection.MODELS, "Fast punctuated ASR for Japanese, English, Chinese, and Korean."),
    LicenseComponent("ReazonSpeech Zipformer ja-en", "2025-01-17", "Apache-2.0", "https://github.com/reazon-research/ReazonSpeech", "apache-2.0.txt", LicenseSection.MODELS, "Ultra-fast bilingual Japanese/English ASR."),
    LicenseComponent("GigaAM v3 Russian", "v3", "MIT", "https://github.com/salute-developers/GigaAM", "mit.txt", LicenseSection.MODELS, "Dedicated Russian speech recognizer with punctuation."),
    LicenseComponent("OpenAI Whisper Base / Small (sherpa-onnx int8)", "int8", "MIT", "https://github.com/openai/whisper", "mit.txt", LicenseSection.MODELS, "Multilingual speech recognition."),
    LicenseComponent("OPUS-MT / Helsinki-NLP Translation Models", "Xenova ONNX", "Apache-2.0 / CC-BY-4.0", "https://github.com/Helsinki-NLP/Opus-MT", "apache-2.0.txt", LicenseSection.MODELS, "Per-language neural translation pairs (en-de and ru-en are CC-BY-4.0)."),
    LicenseComponent("Meta M2M100 418M (Xenova ONNX)", "418M", "MIT", "https://github.com/facebookresearch/fairseq", "mit.txt", LicenseSection.MODELS, "Direct multilingual any-to-any translation."),
)

fun renderLicenseIndex(): String = JsonOutput.prettyPrint(
    JsonOutput.toJson(
        mapOf(
            "sourceNotice" to "Kaigi Script is built with open-source software and on-device models. " +
                "Eigen (MPL-2.0, unmodified) source code is available at https://gitlab.com/libeigen/eigen. " +
                "Downloadable speech and translation models are fetched directly from their publishers on demand " +
                "and are not redistributed inside the APK.",
            "sections" to LicenseSection.entries.map { mapOf("id" to it.name, "title" to it.title) },
            "components" to licenseComponents.map { c ->
                mapOf(
                    "name" to c.name,
                    "version" to c.version,
                    "license" to c.license,
                    "url" to c.url,
                    "file" to c.file,
                    "section" to c.section.name,
                    "note" to c.note,
                )
            },
        ),
    ),
) + "\n"

tasks.register("updateLicenses") {
    group = "licenses"
    description = "Regenerates app/src/main/assets/licenses/ from gradle/licenses.gradle.kts."
    val dir = assetsDir
    val indexContent = renderLicenseIndex()
    val texts = licenseTexts.toMap()
    doLast {
        dir.mkdirs()
        texts.forEach { (file, content) -> dir.resolve(file).writeText(content) }
        dir.resolve("index.json").writeText(indexContent)
        val keep = texts.keys + "index.json"
        dir.listFiles()?.filter { it.name !in keep }?.forEach { it.delete() }
    }
}

tasks.register("verifyLicenses") {
    group = "verification"
    description = "Verifies committed open-source license notices match gradle/licenses.gradle.kts."
    mustRunAfter("updateLicenses")
    val dir = assetsDir
    val indexContent = renderLicenseIndex()
    val texts = licenseTexts.toMap()
    val refs = licenseComponents.map { it.name to it.file }
    doLast {
        val problems = mutableListOf<String>()
        val indexFile = dir.resolve("index.json")
        if (!indexFile.isFile || indexFile.readText() != indexContent) {
            problems += "index.json is missing or out of date"
        }
        texts.forEach { (file, expected) ->
            val actual = dir.resolve(file).takeIf { it.isFile }?.readText()
            if (actual != expected) problems += "$file is missing or out of date"
        }
        refs.forEach { (name, file) ->
            if (file !in texts) problems += "Component $name references unknown file $file"
        }
        if (problems.isNotEmpty()) {
            throw GradleException(
                "License notices are stale:\n  " + problems.joinToString("\n  ") +
                    "\nRun ./gradlew :app:updateLicenses and commit the result.",
            )
        }
    }
}

tasks.matching { it.name == "check" }.configureEach { dependsOn("verifyLicenses") }
