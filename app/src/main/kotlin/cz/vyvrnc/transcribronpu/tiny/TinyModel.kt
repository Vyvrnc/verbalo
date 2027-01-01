package cz.vyvrnc.transcribronpu.tiny

import android.content.Context
import dev.soupslurpr.transcribro.R
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/**
 * The tinyasr language packs (Apache 2.0) plus the voice activity model they share (MIT), from
 * TelegramMessenger/TinyASR on Hugging Face at a pinned revision. Small enough (30-40 MB a pack)
 * that an interrupted download simply starts over.
 */
object TinyModel {
    private const val BASE =
        "https://huggingface.co/TelegramMessenger/TinyASR/resolve/e536ec4abc61625b162a37275b9bdb6b23c1cc5d/models"

    /** One file on the server; [sha256] is of the compressed download, [size] of the unpacked file. */
    open class Part(val name: String, val gzSize: Long, val size: Long, val sha256: String)

    /** [languages] are ISO codes, as Whisper and the calling apps use them. */
    class Pack(name: String, gzSize: Long, size: Long, sha256: String, languages: String) : Part(name, gzSize, size, sha256) {
        val languages: List<String> = languages.split(' ')
    }

    private val VAD = Part("silero_vad.onnx", 1_936_861, 2_204_103,
        "4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13")

    /** Every language is listed in one pack only. */
    val PACKS: List<Pack> = listOf(
        Pack("en-ru-uk.tzf", 33_400_935, 38_257_705,
            "5215d4e6c90b9c119f1267862d83833ba5b6ea9c28c5df4ebefe4265e26f2f53", "en ru uk"),
        Pack("en-es-it-pt.tzf", 32_201_841, 36_923_569,
            "7f2dcfcf16abd076769291aff538afa48ae08697c1ec69b90c7b9896f28b2e20", "es it pt"),
        Pack("fr-de.tzf", 32_274_593, 37_013_290,
            "bad824503ae2250abab9004e36e863746e540209e01200a2294314e185a6b226", "fr de"),
        Pack("pl-cs-sk.tzf", 31_813_763, 39_697_123,
            "66ecf9a7b787e9dc77e8b1eb56357e38f309101ea8c531825b34961f8da891fd", "pl cs sk"),
        Pack("nl-sv-no-da-is-af.tzf", 38_278_216, 42_774_575,
            "f3953e13b986071c11fc333ae6d9ca973fc0a67e9364fb5203e4ac7082e8d234", "nl sv no da is af"),
        Pack("ro-sq.tzf", 36_809_390, 41_175_750,
            "3ded1e7a2330cf38ebabbf1521d90f91ab6f3c32fbf01be009910fc190546d91", "ro sq"),
        Pack("hu-fi-et.tzf", 37_774_766, 42_240_304,
            "1a9748a89206e1dd0d34111d36e9c26e6ce81118da9258287601adcaaebca353", "hu fi et"),
        Pack("el.tzf", 35_845_004, 40_113_843,
            "d3f8672c1908d2bcc34c92ee33b32ea89deea0c0e94559b923d5b4a7f3cc2361", "el"),
        Pack("bg-sr-hr-bs-sl-mk.tzf", 36_792_910, 41_178_617,
            "5a0818f88129b4ca15a6e5684901329a056661d9b8b8025d69ac8bb242d9d189", "bg sr hr bs sl mk"),
        Pack("be.tzf", 36_771_925, 41_182_431,
            "550c75a2e67f7d9a8f9a294a30d174ea3d4e6823035ce7905581f034c406f744", "be"),
        Pack("lt-lv.tzf", 36_807_639, 41_175_992,
            "908d833e27a77289c20ff114b9567e45836d33eb7b79af037df649906b7d6991", "lt lv"),
        Pack("hi-mr-ur.tzf", 31_845_582, 42_916_681,
            "e3e961db0dfb0fc7508b70015280a1e7aae97d5a458840ca08b7d475e59a94ed", "hi mr ur"),
        Pack("bn.tzf", 35_834_382, 40_115_488,
            "acf676cdf33b97072f83224a5af7af105f1a4d86d7e448b6a4afc5d387cba791", "bn"),
        Pack("gu-bn-pa-si-or-as.tzf", 38_290_793, 42_788_832,
            "5199fb8981ed019731d7baa1b078043607814b9c10ee76f0ef741a4583d9c83d", "gu pa si or as"),
        Pack("ta-te-kn-ml.tzf", 38_749_394, 43_324_246,
            "650a602c38c3472f0edc7aed79419fa059dc1b8887dc2e49e2333503add04853", "ta te kn ml"),
        Pack("zh.tzf", 37_248_428, 49_852_403,
            "533cd1ccf30fc6f4e0308dfa81f80f0323bacc51a927c1850a24e7a8e176bb59", "zh"),
        Pack("ja.tzf", 38_764_152, 43_302_166,
            "a45ae9ceefd835f445129186d305162ee40a2c7603b2c8bd762e4a51cbb303d7", "ja"),
        Pack("yue.tzf", 39_728_127, 44_359_429,
            "8e7cce5aed5c546930259bb7f0eb5073b72194c2a403775b5b30e00c32fec29e", "yue"),
        Pack("ko.tzf", 37_771_646, 42_241_406,
            "90628502ceb88b0d06f7d47a0d01f2a2c5be7ff5df940050c8a58837396a24f0", "ko"),
        Pack("ar.tzf", 31_288_180, 47_732_701,
            "ab77dcb6a17fd2b4b0d0ecf1534f6b1147ab28dbabcd6e5a4c4340bdd5eeb4e3", "ar"),
        Pack("fa.tzf", 35_815_690, 40_114_515,
            "88dce8f9af55e337f325834222808017fe5764a35e5a8ac52375b4779808e71f", "fa"),
        Pack("am.tzf", 36_730_123, 41_182_851,
            "51a75b6df8bdc1b1d220015c5a9849499dfe63b8e1c59b7e9d4fa5777f6bb827", "am"),
        Pack("ku.tzf", 36_787_158, 41_178_347,
            "142e1985f19571e75761fecd7d40d27d67f6c21090e4245cdebbb28205b08ae8", "ku"),
        Pack("he.tzf", 37_799_563, 42_249_722,
            "dcda824d137c690816796803af6dfccaab82beb3a1d9387e446803b12aa2d365", "he"),
        Pack("id-ms.tzf", 31_307_736, 37_020_915,
            "5f4dc3a9a59b4ffbac3dfcef3cbd487c1859cb3967f38c1400e7a85230ae7eac", "id ms"),
        Pack("vi.tzf", 36_794_068, 41_179_177,
            "57435cb0ccc03aabd571b15fe550dcb5474f7abc75d4e7f541aaa7d5cf6d25fe", "vi"),
        Pack("th-lo.tzf", 36_804_870, 41_183_271,
            "0293cfe94a3a344c308365e348570427d6436f7bcc737da961d69eedc4c2b7d8", "th lo"),
        Pack("my.tzf", 35_838_550, 40_117_529,
            "d0deec7b8c745e5f66424c3b98e745d300b0c5f881372a040216dfcbdffda7ce", "my"),
        Pack("en-km.tzf", 30_127_841, 34_618_350,
            "3c967ecf85208ef859f8610084df306b844f01a82f072aeda1413f960774d590", "km"),
        Pack("tr-az.tzf", 31_313_496, 37_020_527,
            "8c24de3262e4615cb0734a32be7ebf9e48eaddf60d9a9bfd4f95d16bb0691a78", "tr az"),
        Pack("uz.tzf", 34_192_838, 39_151_265,
            "28593eb4d94907077162a508c3953913e25ee1ae7e1c49888812e86e4a955546", "uz"),
        Pack("kk-ky.tzf", 37_766_858, 42_249_763,
            "9af0bc3bb49824d7c5e02a9f81118b19d5d8984af75479a8ab18e8e0ccc7bd12", "kk ky"),
        Pack("tg.tzf", 36_742_394, 41_182_427,
            "362f72d70df36b7c7dfeb78b440165d2c3035468dcb39eed0997aa371ebe2f69", "tg"),
        Pack("tk.tzf", 36_778_359, 41_178_490,
            "17c8a03f92f6a80f3d20536fea81b685b8fe801f7b2226c767cf0f27fb27c967", "tk"),
        Pack("mn.tzf", 36_715_471, 41_184_009,
            "4ad0c074a4996f2e7de27a96504b5967fb53dc218b1c701c7c7b34d87f50f295", "mn"),
        Pack("tt-ba.tzf", 37_754_681, 42_248_672,
            "3417ec872ce7cd9fff0935534a01d788d05b66d5c3e1b6c84f2b46d020442052", "tt ba"),
        Pack("ka-hy.tzf", 36_813_389, 41_183_471,
            "28977ea8f4dae34968e1bc8f717dc8c34773fdbad97e5991c4fa369e22e5d73b", "ka hy"),
    )

    /** ISO code -> the pack's own code where it differs (the most common written form). */
    private val CODES = mapOf("no" to "no-Bokmål", "zh" to "zh-Hans", "uz" to "uz-Latn", "ku" to "ku-Kurmanji")

    private val lock = Mutex()

    fun pack(language: String): Pack? = PACKS.firstOrNull { language in it.languages }

    /** The code the model knows [language] under. */
    fun modelCode(language: String): String = CODES[language] ?: language

    private fun file(context: Context, part: Part) =
        File(context.getExternalFilesDir("models") ?: File(context.filesDir, "models"), part.name)

    fun model(context: Context, pack: Pack): File = file(context, pack)
    fun vad(context: Context): File = file(context, VAD)

    /** Files are renamed into place only after their SHA-256 matched, so the sizes suffice here. */
    fun ready(context: Context, pack: Pack): Boolean =
        listOf(VAD, pack).all { file(context, it).length() == it.size }

    suspend fun download(
        context: Context, pack: Pack, onProgress: (phase: String, done: Long, total: Long) -> Unit,
    ) = lock.withLock {
        val parts = listOf(VAD, pack)
        val total = parts.sumOf { it.gzSize }
        var before = 0L
        for (part in parts) {
            val target = file(context, part)
            if (target.length() != part.size) fetch(context, part, target) { done ->
                onProgress(context.getString(R.string.npu_phase_downloading, "tinyasr"), before + done, total)
            }
            before += part.gzSize
        }
    }

    private suspend fun fetch(context: Context, part: Part, target: File, onProgress: (Long) -> Unit) {
        target.parentFile?.mkdirs()
        val temp = File(target.path + ".part")
        // Transparent decompression would hide the bytes the checksum is of.
        val conn = (URL("$BASE/${part.name}.gz").openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 60_000
            setRequestProperty("Accept-Encoding", "identity")
        }
        try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) error("HTTP ${conn.responseCode} ${conn.responseMessage}")
            val digest = MessageDigest.getInstance("SHA-256")
            var written = 0L
            DigestInputStream(conn.inputStream, digest).use { raw ->
                temp.outputStream().use { out ->
                    val input = GZIPInputStream(raw, 1 shl 16)
                    val buf = ByteArray(1 shl 16)
                    var lastReport = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        written += n
                        if (written > part.size) break   // not our file; fails the check below
                        out.write(buf, 0, n)
                        if (written - lastReport > (1 shl 20)) {
                            lastReport = written
                            onProgress(written * part.gzSize / part.size)
                        }
                    }
                    if (written == part.size) while (raw.read(buf) >= 0) { /* the rest of the stream, for the checksum */ }
                }
            }
            val hex = digest.digest().joinToString("") { "%02x".format(it) }
            if (written != part.size || hex != part.sha256) error(context.getString(R.string.llm_error_checksum))
            if (!temp.renameTo(target)) error(context.getString(R.string.llm_error_rename, temp.name))
        } finally {
            conn.disconnect()
            temp.delete()   // a no-op once renamed
        }
    }
}
