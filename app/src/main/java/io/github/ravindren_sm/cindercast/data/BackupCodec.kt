package io.github.ravindren_sm.cindercast.data

import io.github.ravindren_sm.cindercast.profiles.ProfileSnapshot
import io.github.ravindren_sm.cindercast.profiles.db.CustomChannelGroupEntity
import io.github.ravindren_sm.cindercast.profiles.db.CustomChannelGroupMemberEntity
import io.github.ravindren_sm.cindercast.profiles.db.FavoriteEntity
import io.github.ravindren_sm.cindercast.profiles.db.HiddenCategoryEntity
import io.github.ravindren_sm.cindercast.profiles.db.HistoryEntity
import io.github.ravindren_sm.cindercast.profiles.db.HouseholdEntity
import io.github.ravindren_sm.cindercast.profiles.db.KidsAllowedCategoryEntity
import io.github.ravindren_sm.cindercast.profiles.db.PinnedCategoryEntity
import io.github.ravindren_sm.cindercast.profiles.db.ProfileEntity
import io.github.ravindren_sm.cindercast.profiles.db.RecentSearchEntity
import io.github.ravindren_sm.cindercast.profiles.db.SportsReminderEntity
import io.github.ravindren_sm.cindercast.profiles.db.ViewingStatEntity
import io.github.ravindren_sm.cindercast.provider.AesGcmBox
import io.github.ravindren_sm.cindercast.provider.PortalSettings
import io.github.ravindren_sm.cindercast.provider.SealedBoxException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.security.SecureRandom
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Full portable backup payload (JSON v1) covering household profiles, PIN hash, catalog rules,
 * favorites, watch history, sports reminders, sealed credentials, saved searches, and player prefs.
 *
 * [toString] redacts all credential fields.
 */
data class BackupPayload(
    val version: Int = BackupCodec.CURRENT_VERSION,
    val exportedAtMs: Long,
    val profileSnapshot: ProfileSnapshot,
    val portalSettings: PortalSettings? = null,
    val tmdbKey: String? = null,
    val contentPolicies: Map<Long, ContentPolicy> = emptyMap(),
    val savedSearches: Map<Long, List<SavedSearch>> = emptyMap(),
    val playerPrefs: Map<String, String> = emptyMap(),
    val lastProfileId: Long? = null,
) {
    override fun toString(): String =
        "BackupPayload(version=$version, exportedAtMs=$exportedAtMs, profiles=${profileSnapshot.profiles.size}, " +
            "hasPortal=${portalSettings != null}, hasTmdbKey=${tmdbKey != null}, lastProfileId=$lastProfileId)"
}

/**
 * Passphrase-encrypted local backup codec (`CCBK2` header-authenticated envelope + PBKDF2-HMAC-SHA256 + AES-256-GCM).
 * Still reads legacy `CCBK1` backups for backward compatibility.
 *
 * Binary layout:
 * - Bytes `0..4`: `"CCBK2"` magic header (or legacy `"CCBK1"`)
 * - Bytes `5..20`: 16-byte random PBKDF2 salt
 * - Bytes `21..24`: 4-byte big-endian PBKDF2 iteration count (`600_000` default)
 * - Bytes `25..`: [AesGcmBox] sealed JSON payload (for `CCBK2`, AAD binds `"cindercast.backup.v2"` + 25-byte header)
 */
object BackupCodec {
    const val CURRENT_VERSION = 1
    const val MIN_PASSPHRASE_LENGTH = 8
    const val DEFAULT_ITERATIONS = 600_000
    const val PRODUCTION_MIN_ITERATIONS = 100_000
    private const val MIN_ITERATIONS = 1_000
    private const val MAX_ITERATIONS = 2_000_000
    private const val SALT_BYTES = 16
    private const val HEADER_BYTES = 5 + SALT_BYTES + 4
    private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
    private val MAGIC_V1 = "CCBK1".toByteArray(Charsets.US_ASCII)
    private val MAGIC_V2 = "CCBK2".toByteArray(Charsets.US_ASCII)
    private val AAD_V1 = "cindercast.backup.v1".toByteArray(Charsets.UTF_8)
    private val AAD_V2_PREFIX = "cindercast.backup.v2:".toByteArray(Charsets.UTF_8)
    private val json = Json { ignoreUnknownKeys = true }

    fun seal(
        payload: BackupPayload,
        passphrase: String,
        iterations: Int = DEFAULT_ITERATIONS,
        random: SecureRandom = SecureRandom(),
    ): ByteArray {
        require(passphrase.length >= MIN_PASSPHRASE_LENGTH) {
            "Passphrase must be at least $MIN_PASSPHRASE_LENGTH characters."
        }
        require(iterations in MIN_ITERATIONS..MAX_ITERATIONS) { "Invalid PBKDF2 iteration count." }
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val key = deriveKey(passphrase, salt, iterations)
        val header = ByteArray(HEADER_BYTES).also { h ->
            System.arraycopy(MAGIC_V2, 0, h, 0, MAGIC_V2.size)
            System.arraycopy(salt, 0, h, 5, SALT_BYTES)
            h[21] = (iterations ushr 24).toByte()
            h[22] = (iterations ushr 16).toByte()
            h[23] = (iterations ushr 8).toByte()
            h[24] = iterations.toByte()
        }
        val aad = AAD_V2_PREFIX + header
        val plaintext = encodeJson(payload).toByteArray(Charsets.UTF_8)
        val sealed = AesGcmBox(key).seal(plaintext, aad)
        return ByteArray(HEADER_BYTES + sealed.size).also { out ->
            System.arraycopy(header, 0, out, 0, HEADER_BYTES)
            System.arraycopy(sealed, 0, out, HEADER_BYTES, sealed.size)
        }
    }

    @Throws(SealedBoxException::class)
    fun open(bytes: ByteArray, passphrase: String): BackupPayload =
        open(bytes, passphrase, minIterations = PRODUCTION_MIN_ITERATIONS)

    @Throws(SealedBoxException::class)
    internal fun open(bytes: ByteArray, passphrase: String, minIterations: Int): BackupPayload {
        if (passphrase.isEmpty()) throw SealedBoxException("passphrase required")
        if (bytes.size < HEADER_BYTES) throw SealedBoxException("unrecognized backup format")
        val isV2 = MAGIC_V2.indices.all { bytes[it] == MAGIC_V2[it] }
        val isV1 = !isV2 && MAGIC_V1.indices.all { bytes[it] == MAGIC_V1[it] }
        if (!isV2 && !isV1) throw SealedBoxException("unrecognized backup format")
        val header = bytes.copyOfRange(0, HEADER_BYTES)
        val salt = bytes.copyOfRange(5, 5 + SALT_BYTES)
        val iterations = ((bytes[21].toInt() and 0xFF) shl 24) or
            ((bytes[22].toInt() and 0xFF) shl 16) or
            ((bytes[23].toInt() and 0xFF) shl 8) or
            (bytes[24].toInt() and 0xFF)
        if (iterations !in minIterations.coerceAtLeast(MIN_ITERATIONS)..MAX_ITERATIONS) {
            throw SealedBoxException("unsupported backup parameters")
        }

        val key = try {
            deriveKey(passphrase, salt, iterations)
        } catch (_: Exception) {
            throw SealedBoxException("key derivation failed")
        }
        val aad = if (isV2) AAD_V2_PREFIX + header else AAD_V1
        val sealedSlice = bytes.copyOfRange(HEADER_BYTES, bytes.size)
        val plaintext = AesGcmBox(key).open(sealedSlice, aad)
        return try {
            val payload = decodeJson(String(plaintext, Charsets.UTF_8))
                ?: throw SealedBoxException("unreadable backup payload")
            if (payload.version != CURRENT_VERSION) throw SealedBoxException("unsupported backup version")
            payload
        } catch (e: SealedBoxException) {
            throw e
        } catch (_: Exception) {
            throw SealedBoxException("unreadable backup payload")
        }
    }

    private fun deriveKey(passphrase: String, salt: ByteArray, iterations: Int): SecretKey {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, 256)
        return try {
            val encoded = SecretKeyFactory.getInstance(PBKDF2_ALGORITHM).generateSecret(spec).encoded
            SecretKeySpec(encoded, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    internal fun encodeJson(p: BackupPayload): String = buildJsonObject {
        put("version", p.version)
        put("exportedAtMs", p.exportedAtMs)
        put("profileSnapshot", encodeSnapshot(p.profileSnapshot))
        p.portalSettings?.let { ps ->
            put("portalSettings", buildJsonObject {
                put("portalUrl", ps.portalUrl)
                put("mac", ps.mac)
                put("serial", ps.serial)
                put("deviceId", ps.deviceId)
                put("deviceId2", ps.deviceId2)
                put("stbType", ps.stbType)
                put("signature", ps.signature)
            })
        }
        p.tmdbKey?.let { put("tmdbKey", it) }
        put("contentPolicies", buildJsonObject {
            for ((pid, policy) in p.contentPolicies) {
                put(pid.toString(), buildJsonObject {
                    policy.minRating?.let { put("minRating", it) }
                    put("hideUnrated", policy.hideUnrated)
                    policy.allowedCategoryIds?.let { allowed ->
                        put("allowedCategoryIds", buildJsonArray { allowed.forEach { add(JsonPrimitive(it)) } })
                    }
                    if (policy.hiddenCategoryIds.isNotEmpty()) {
                        put("hiddenCategoryIds", buildJsonArray { policy.hiddenCategoryIds.forEach { add(JsonPrimitive(it)) } })
                    }
                })
            }
        })
        put("savedSearches", buildJsonObject {
            for ((pid, list) in p.savedSearches) {
                put(pid.toString(), json.parseToJsonElement(SavedSearchCodec.encode(list)))
            }
        })
        put("playerPrefs", buildJsonObject {
            for ((k, v) in p.playerPrefs) put(k, v)
        })
        p.lastProfileId?.let { put("lastProfileId", it) }
    }.toString()

    internal fun decodeJson(raw: String): BackupPayload? {
        val root = json.parseToJsonElement(raw) as? JsonObject ?: return null
        val version = root.int("version") ?: return null
        val exportedAtMs = root.long("exportedAtMs") ?: 0L
        val snapshotObj = root["profileSnapshot"] as? JsonObject ?: return null
        val snapshot = decodeSnapshot(snapshotObj) ?: return null

        val portalSettings = (root["portalSettings"] as? JsonObject)?.let { ps ->
            val url = ps.str("portalUrl").orEmpty()
            val mac = ps.str("mac").orEmpty()
            (PortalSettings.validate(
                url,
                mac,
                ps.str("serial").orEmpty(),
                ps.str("deviceId").orEmpty(),
                ps.str("deviceId2").orEmpty(),
                ps.str("stbType").orEmpty(),
                ps.str("signature").orEmpty(),
            ) as? PortalSettings.Result.Valid)?.settings
        }
        val tmdbKey = root.str("tmdbKey")?.takeIf { it.isNotBlank() }

        val contentPolicies = LinkedHashMap<Long, ContentPolicy>()
        (root["contentPolicies"] as? JsonObject)?.forEach { (k, v) ->
            val pid = k.toLongOrNull() ?: return@forEach
            val po = v as? JsonObject ?: return@forEach
            val allowed = (po["allowedCategoryIds"] as? JsonArray)?.mapNotNull { it.strOrNull() }?.toSet()
            val hidden = (po["hiddenCategoryIds"] as? JsonArray)?.mapNotNull { it.strOrNull() }?.toSet().orEmpty()
            contentPolicies[pid] = ContentPolicy(
                minRating = po.double("minRating"),
                hideUnrated = po.bool("hideUnrated") ?: false,
                allowedCategoryIds = allowed,
                hiddenCategoryIds = hidden,
            )
        }

        val savedSearches = LinkedHashMap<Long, List<SavedSearch>>()
        (root["savedSearches"] as? JsonObject)?.forEach { (k, v) ->
            val pid = k.toLongOrNull() ?: return@forEach
            if (v is JsonArray) savedSearches[pid] = SavedSearchCodec.decode(v.toString())
        }

        val playerPrefs = LinkedHashMap<String, String>()
        (root["playerPrefs"] as? JsonObject)?.forEach { (k, v) ->
            v.strOrNull()?.let { playerPrefs[k] = it }
        }

        val lastProfileId = root.long("lastProfileId")
        return BackupPayload(
            version = version,
            exportedAtMs = exportedAtMs,
            profileSnapshot = snapshot,
            portalSettings = portalSettings,
            tmdbKey = tmdbKey,
            contentPolicies = contentPolicies,
            savedSearches = savedSearches,
            playerPrefs = playerPrefs,
            lastProfileId = lastProfileId,
        )
    }

    private fun encodeSnapshot(s: ProfileSnapshot): JsonObject = buildJsonObject {
        put("profiles", buildJsonArray {
            s.profiles.forEach { p ->
                add(buildJsonObject {
                    put("id", p.id); put("name", p.name); put("colorIndex", p.colorIndex)
                    put("isKids", p.isKids); put("maxAgeLevel", p.maxAgeLevel)
                    put("showAdultCategories", p.showAdultCategories); put("createdAt", p.createdAt)
                })
            }
        })
        s.household?.let { h ->
            put("household", buildJsonObject {
                put("id", h.id)
                h.pinAlgorithm?.let { put("pinAlgorithm", it) }
                put("pinIterations", h.pinIterations)
                h.pinSalt?.let { put("pinSaltHex", it.toHex()) }
                h.pinHash?.let { put("pinHashHex", it.toHex()) }
                put("failedAttempts", h.failedAttempts)
                put("lockedUntil", h.lockedUntil)
            })
        }
        put("kidsAllowed", buildJsonArray {
            s.kidsAllowed.forEach { c ->
                add(buildJsonObject { put("profileId", c.profileId); put("categoryId", c.categoryId); put("title", c.title) })
            }
        })
        put("hiddenCategories", buildJsonArray {
            s.hiddenCategories.forEach { c ->
                add(buildJsonObject { put("profileId", c.profileId); put("kind", c.kind); put("categoryId", c.categoryId); put("title", c.title) })
            }
        })
        put("pinnedCategories", buildJsonArray {
            s.pinnedCategories.forEach { c ->
                add(buildJsonObject { put("profileId", c.profileId); put("kind", c.kind); put("categoryId", c.categoryId); put("title", c.title); put("position", c.position) })
            }
        })
        put("customGroups", buildJsonArray {
            s.customGroups.forEach { g ->
                add(buildJsonObject { put("id", g.id); put("profileId", g.profileId); put("name", g.name); put("position", g.position) })
            }
        })
        put("customGroupMembers", buildJsonArray {
            s.customGroupMembers.forEach { m ->
                add(buildJsonObject {
                    put("groupId", m.groupId); put("channelId", m.channelId); put("channelNumber", m.channelNumber)
                    put("channelName", m.channelName); m.playCmd?.let { put("playCmd", it) }; m.logo?.let { put("logo", it) }
                    put("position", m.position)
                })
            }
        })
        put("favorites", buildJsonArray {
            s.favorites.forEach { f ->
                add(buildJsonObject {
                    put("profileId", f.profileId); put("kind", f.kind); put("refId", f.refId)
                    put("name", f.name); f.posterUri?.let { put("posterUri", it) }; put("addedAt", f.addedAt)
                    f.playCmd?.let { put("playCmd", it) }; f.number?.let { put("number", it) }; f.year?.let { put("year", it) }
                    f.description?.let { put("description", it) }; f.actors?.let { put("actors", it) }; f.director?.let { put("director", it) }
                    f.genres?.let { put("genres", it) }; f.age?.let { put("age", it) }
                    f.imdbRating?.let { put("imdbRating", it) }; f.kinopoiskRating?.let { put("kinopoiskRating", it) }
                })
            }
        })
        put("history", buildJsonArray {
            s.history.forEach { h ->
                add(buildJsonObject {
                    put("profileId", h.profileId); put("resumeKey", h.resumeKey); put("kind", h.kind)
                    put("titleId", h.titleId); put("title", h.title); h.subtitle?.let { put("subtitle", it) }
                    h.posterUri?.let { put("posterUri", it) }; put("positionMs", h.positionMs); put("durationMs", h.durationMs)
                    put("completed", h.completed); put("updatedAt", h.updatedAt); h.playCmd?.let { put("playCmd", it) }
                })
            }
        })
        put("recentSearches", buildJsonArray {
            s.recentSearches.forEach { r ->
                add(buildJsonObject { put("profileId", r.profileId); put("text", r.text); put("lastUsedAt", r.lastUsedAt) })
            }
        })
        put("viewingStats", buildJsonArray {
            s.viewingStats.forEach { st ->
                add(buildJsonObject {
                    put("profileId", st.profileId); put("kind", st.kind); put("key", st.key)
                    put("label", st.label); put("count", st.count); put("lastAt", st.lastAt)
                })
            }
        })
        put("sportsReminders", buildJsonArray {
            s.sportsReminders.forEach { r ->
                add(buildJsonObject {
                    put("profileId", r.profileId); put("reminderId", r.reminderId); put("channelId", r.channelId)
                    put("channelNumber", r.channelNumber); put("channelName", r.channelName); r.channelCmd?.let { put("channelCmd", it) }
                    put("programmeName", r.programmeName); put("startSec", r.startSec); put("stopSec", r.stopSec)
                    put("leadMinutes", r.leadMinutes); put("triggered", r.triggered); put("dismissed", r.dismissed)
                })
            }
        })
    }

    private fun decodeSnapshot(o: JsonObject): ProfileSnapshot? {
        val profiles = (o["profiles"] as? JsonArray).orEmpty().mapNotNull { el ->
            val p = el as? JsonObject ?: return@mapNotNull null
            ProfileEntity(
                id = p.long("id") ?: return@mapNotNull null,
                name = p.str("name") ?: return@mapNotNull null,
                colorIndex = p.int("colorIndex") ?: 0,
                isKids = p.bool("isKids") ?: false,
                maxAgeLevel = p.int("maxAgeLevel") ?: 8,
                showAdultCategories = p.bool("showAdultCategories") ?: false,
                createdAt = p.long("createdAt") ?: 0L,
            )
        }
        val household = (o["household"] as? JsonObject)?.let { h ->
            HouseholdEntity(
                id = h.int("id") ?: 1,
                pinAlgorithm = h.str("pinAlgorithm"),
                pinIterations = h.int("pinIterations") ?: 0,
                pinSalt = h.str("pinSaltHex")?.fromHex(),
                pinHash = h.str("pinHashHex")?.fromHex(),
                failedAttempts = h.int("failedAttempts") ?: 0,
                lockedUntil = h.long("lockedUntil") ?: 0L,
            )
        }
        val kidsAllowed = (o["kidsAllowed"] as? JsonArray).orEmpty().mapNotNull { el ->
            val c = el as? JsonObject ?: return@mapNotNull null
            KidsAllowedCategoryEntity(
                profileId = c.long("profileId") ?: return@mapNotNull null,
                categoryId = c.str("categoryId") ?: return@mapNotNull null,
                title = c.str("title").orEmpty(),
            )
        }
        val hiddenCategories = (o["hiddenCategories"] as? JsonArray).orEmpty().mapNotNull { el ->
            val c = el as? JsonObject ?: return@mapNotNull null
            HiddenCategoryEntity(
                profileId = c.long("profileId") ?: return@mapNotNull null,
                kind = c.str("kind") ?: return@mapNotNull null,
                categoryId = c.str("categoryId") ?: return@mapNotNull null,
                title = c.str("title").orEmpty(),
            )
        }
        val pinnedCategories = (o["pinnedCategories"] as? JsonArray).orEmpty().mapNotNull { el ->
            val c = el as? JsonObject ?: return@mapNotNull null
            PinnedCategoryEntity(
                profileId = c.long("profileId") ?: return@mapNotNull null,
                kind = c.str("kind") ?: return@mapNotNull null,
                categoryId = c.str("categoryId") ?: return@mapNotNull null,
                title = c.str("title").orEmpty(),
                position = c.int("position") ?: 0,
            )
        }
        val customGroups = (o["customGroups"] as? JsonArray).orEmpty().mapNotNull { el ->
            val g = el as? JsonObject ?: return@mapNotNull null
            CustomChannelGroupEntity(
                id = g.long("id") ?: return@mapNotNull null,
                profileId = g.long("profileId") ?: return@mapNotNull null,
                name = g.str("name") ?: return@mapNotNull null,
                position = g.int("position") ?: 0,
            )
        }
        val customGroupMembers = (o["customGroupMembers"] as? JsonArray).orEmpty().mapNotNull { el ->
            val m = el as? JsonObject ?: return@mapNotNull null
            CustomChannelGroupMemberEntity(
                groupId = m.long("groupId") ?: return@mapNotNull null,
                channelId = m.str("channelId") ?: return@mapNotNull null,
                channelNumber = m.str("channelNumber").orEmpty(),
                channelName = m.str("channelName").orEmpty(),
                playCmd = m.str("playCmd"),
                logo = m.str("logo"),
                position = m.int("position") ?: 0,
            )
        }
        val favorites = (o["favorites"] as? JsonArray).orEmpty().mapNotNull { el ->
            val f = el as? JsonObject ?: return@mapNotNull null
            FavoriteEntity(
                profileId = f.long("profileId") ?: return@mapNotNull null,
                kind = f.str("kind") ?: return@mapNotNull null,
                refId = f.str("refId") ?: return@mapNotNull null,
                name = f.str("name").orEmpty(),
                posterUri = f.str("posterUri"),
                addedAt = f.long("addedAt") ?: 0L,
                playCmd = f.str("playCmd"),
                number = f.str("number"),
                year = f.str("year"),
                description = f.str("description"),
                actors = f.str("actors"),
                director = f.str("director"),
                genres = f.str("genres"),
                age = f.str("age"),
                imdbRating = f.double("imdbRating"),
                kinopoiskRating = f.double("kinopoiskRating"),
            )
        }
        val history = (o["history"] as? JsonArray).orEmpty().mapNotNull { el ->
            val h = el as? JsonObject ?: return@mapNotNull null
            HistoryEntity(
                profileId = h.long("profileId") ?: return@mapNotNull null,
                resumeKey = h.str("resumeKey") ?: return@mapNotNull null,
                kind = h.str("kind") ?: return@mapNotNull null,
                titleId = h.str("titleId") ?: return@mapNotNull null,
                title = h.str("title").orEmpty(),
                subtitle = h.str("subtitle"),
                posterUri = h.str("posterUri"),
                positionMs = h.long("positionMs") ?: 0L,
                durationMs = h.long("durationMs") ?: 0L,
                completed = h.bool("completed") ?: false,
                updatedAt = h.long("updatedAt") ?: 0L,
                playCmd = h.str("playCmd"),
            )
        }
        val recentSearches = (o["recentSearches"] as? JsonArray).orEmpty().mapNotNull { el ->
            val r = el as? JsonObject ?: return@mapNotNull null
            RecentSearchEntity(
                profileId = r.long("profileId") ?: return@mapNotNull null,
                text = r.str("text") ?: return@mapNotNull null,
                lastUsedAt = r.long("lastUsedAt") ?: 0L,
            )
        }
        val viewingStats = (o["viewingStats"] as? JsonArray).orEmpty().mapNotNull { el ->
            val st = el as? JsonObject ?: return@mapNotNull null
            ViewingStatEntity(
                profileId = st.long("profileId") ?: return@mapNotNull null,
                kind = st.str("kind") ?: return@mapNotNull null,
                key = st.str("key") ?: return@mapNotNull null,
                label = st.str("label").orEmpty(),
                count = st.int("count") ?: 0,
                lastAt = st.long("lastAt") ?: 0L,
            )
        }
        val sportsReminders = (o["sportsReminders"] as? JsonArray).orEmpty().mapNotNull { el ->
            val r = el as? JsonObject ?: return@mapNotNull null
            SportsReminderEntity(
                profileId = r.long("profileId") ?: return@mapNotNull null,
                reminderId = r.str("reminderId") ?: return@mapNotNull null,
                channelId = r.str("channelId") ?: return@mapNotNull null,
                channelNumber = r.str("channelNumber").orEmpty(),
                channelName = r.str("channelName").orEmpty(),
                channelCmd = r.str("channelCmd"),
                programmeName = r.str("programmeName").orEmpty(),
                startSec = r.long("startSec") ?: 0L,
                stopSec = r.long("stopSec") ?: 0L,
                leadMinutes = r.int("leadMinutes") ?: 5,
                triggered = r.bool("triggered") ?: false,
                dismissed = r.bool("dismissed") ?: false,
            )
        }
        return ProfileSnapshot(
            profiles = profiles,
            household = household,
            kidsAllowed = kidsAllowed,
            hiddenCategories = hiddenCategories,
            pinnedCategories = pinnedCategories,
            customGroups = customGroups,
            customGroupMembers = customGroupMembers,
            favorites = favorites,
            history = history,
            recentSearches = recentSearches,
            viewingStats = viewingStats,
            sportsReminders = sportsReminders,
        )
    }

    private fun JsonElement.strOrNull(): String? = (this as? JsonPrimitive)?.takeUnless { this is JsonNull }?.contentOrNull
    private fun JsonObject.str(k: String): String? = this[k]?.strOrNull()
    private fun JsonObject.int(k: String): Int? = (this[k] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.long(k: String): Long? = (this[k] as? JsonPrimitive)?.longOrNull
    private fun JsonObject.double(k: String): Double? = (this[k] as? JsonPrimitive)?.doubleOrNull
    private fun JsonObject.bool(k: String): Boolean? = (this[k] as? JsonPrimitive)?.booleanOrNull

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
    private fun String.fromHex(): ByteArray? {
        if (length % 2 != 0) return null
        return try {
            ByteArray(length / 2) { i -> substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        } catch (_: NumberFormatException) {
            null
        }
    }
}
