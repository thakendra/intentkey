package ai.intentkey.data

import ai.intentkey.core.action.LanguagePack
import ai.intentkey.net.IntentKeyApi
import kotlinx.coroutines.CancellationException
import java.io.File

/**
 * Language packs: checked and downloaded only when the user asks, with the size shown first and the
 * SHA-256 verified before use. Packs carry no user data and need no install token.
 */
class PackRepository(
    private val api: IntentKeyApi,
    private val privateData: PrivateDataRepository,
    private val dictionaries: DictionaryRepository,
    private val packsDir: File,
) {
    sealed interface Result {
        data object Ok : Result
        data object Unreachable : Result
        data object Corrupt : Result
    }

    suspend fun available(): List<LanguagePack>? = try {
        api.packs().packs
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    suspend fun install(pack: LanguagePack): Result {
        packsDir.mkdirs()
        val target = dictionaries.packFile(pack.language)
        return try {
            api.downloadPack(pack.file, pack.sha256, target)
            val others = privateData.current.packs.filter { it.language != pack.language }
            privateData.setPacks(others + InstalledPack(pack.language, pack.version, pack.file, pack.bytes))
            dictionaries.invalidate(pack.language)
            Result.Ok
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: ai.intentkey.net.ApiException) {
            if (error.code == "checksum_mismatch") Result.Corrupt else Result.Unreachable
        } catch (_: Exception) {
            Result.Unreachable
        }
    }

    suspend fun remove(language: String) {
        dictionaries.packFile(language).delete()
        privateData.setPacks(privateData.current.packs.filter { it.language != language })
        dictionaries.invalidate(language)
    }
}
