package app.wardround.domain

import java.io.File

/**
 * Build-time helper used by scripts/gen_sbar.py: writes the exact de-identified SBAR prompt
 * for every bundled patient, so the bundled handovers are generated from the same
 * de-identification code the app uses at runtime.
 * Usage: ExportPromptsKt <assetsDir> <outDir>
 */
fun main(args: Array<String>) {
    val assets = File(args.getOrElse(0) { "app/src/main/assets" })
    val out = File(args.getOrElse(1) { "build/prompts" }).apply { mkdirs() }
    val roundTime = Regex("\"roundTime\"\\s*:\\s*\"([^\"]+)\"").find(File(assets, "patients/index.json").readText())!!.groupValues[1]
    File(assets, "patients").listFiles { f -> f.name.matches(Regex("p\\d+\\.json")) }!!.sortedBy { it.name }.forEach { f ->
        val r = RecordParser.parse(f.readText())
        val d = Deidentify.deidentify(r, roundTime)
        File(out, "${r.id}.system.txt").writeText(SbarPrompt.SYSTEM)
        File(out, "${r.id}.user.txt").writeText(SbarPrompt.sbarUserPrompt(d))
        println("wrote ${r.id}")
    }
}
