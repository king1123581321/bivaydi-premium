package com.bivaydi.premium.phone

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.provider.CallLog
import android.provider.ContactsContract
import android.telecom.TelecomManager
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * Rehber ve arama kaydı — YALNIZ OKUMA. Kaynaklar sırayla:
 *  1. Android sistem sağlayıcıları (ContactsContract / CallLog). DiLink'te Bluetooth ile eşlenen telefonun rehberi PBAP
 *     ile buraya senkron olabilir; olmayabilir (BYD bazı sürümlerde yalnız kendi telefon uygulamasına aktarır).
 *  2. Sistem rehberi boşsa: BYD'ye özgü bir içerik sağlayıcısı görünürse yalnız okuma denemesi (hata → sessiz düşüş).
 * Arama: ACTION_CALL (CALL_PHONE izniyle; DiLink'te Telecom/HFP istemcisi bağlı telefonda arar), olmazsa ACTION_DIAL.
 * Araca hiçbir komut gönderilmez.
 */
object PhoneRepository {
    private const val TAG = "BivaydiPhone"
    const val MAX_CALLS = 300

    val PERMISSIONS = arrayOf(
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.READ_CALL_LOG,
        Manifest.permission.CALL_PHONE,
        Manifest.permission.READ_PHONE_STATE,
    )

    private fun granted(ctx: Context, perm: String) =
        ContextCompat.checkSelfPermission(ctx, perm) == PackageManager.PERMISSION_GRANTED

    fun canReadContacts(ctx: Context) = granted(ctx, Manifest.permission.READ_CONTACTS)
    fun canReadCallLog(ctx: Context) = granted(ctx, Manifest.permission.READ_CALL_LOG)
    fun canCall(ctx: Context) = granted(ctx, Manifest.permission.CALL_PHONE)
    fun canReadPhoneState(ctx: Context) = granted(ctx, Manifest.permission.READ_PHONE_STATE)

    /** Sistem rehberi (numarası olan kişiler). İzin yoksa / hata → boş. G/Ç iş parçacığında çağrılır. */
    fun loadSystemContacts(ctx: Context): List<PhoneContact> {
        if (!canReadContacts(ctx)) return emptyList()
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.TYPE,
            ContactsContract.CommonDataKinds.Phone.LABEL,
            ContactsContract.CommonDataKinds.Phone.STARRED,
        )
        val byId = LinkedHashMap<Long, PhoneContact>()
        runCatching {
            ctx.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI, projection, null, null,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY + " COLLATE LOCALIZED ASC",
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val name = c.getString(1)?.trim().orEmpty()
                    val number = c.getString(2)?.trim().orEmpty()
                    if (PhoneText.digits(number).length < 3) continue
                    val type = c.getInt(3)
                    val customLabel = c.getString(4)
                    val label = runCatching {
                        ContactsContract.CommonDataKinds.Phone.getTypeLabel(ctx.resources, type, customLabel).toString()
                    }.getOrDefault(customLabel.orEmpty())
                    val starred = c.getInt(5) == 1
                    val prev = byId[id]
                    val num = PhoneNumber(number, label)
                    byId[id] = if (prev == null) {
                        PhoneContact(id, name.ifEmpty { PhoneText.formatNumber(number) }, listOf(num), starred)
                    } else if (prev.numbers.any { PhoneText.numberKey(it.number) == PhoneText.numberKey(number) }) prev
                    else prev.copy(numbers = prev.numbers + num, starred = prev.starred || starred)
                }
            }
        }.onFailure { Log.w(TAG, "Rehber okunamadı", it) }
        return byId.values.toList()
    }

    /** Son aramalar (yeniden eskiye, en çok [MAX_CALLS]). İzin yoksa / hata → boş. */
    fun loadCalls(ctx: Context): List<CallEntry> {
        if (!canReadCallLog(ctx)) return emptyList()
        val out = ArrayList<CallEntry>()
        runCatching {
            ctx.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.DURATION),
                null, null, CallLog.Calls.DATE + " DESC",
            )?.use { c ->
                while (c.moveToNext() && out.size < MAX_CALLS) {
                    out += CallEntry(
                        number = c.getString(0).orEmpty(),
                        name = c.getString(1),
                        type = CallType.fromAndroid(c.getInt(2)),
                        dateMs = c.getLong(3),
                        durationSec = c.getLong(4),
                    )
                }
            }
        }.onFailure { Log.w(TAG, "Arama kaydı okunamadı", it) }
        return out
    }

    /**
     * BYD'ye özgü rehber sağlayıcısı: görünür sağlayıcılar arasında com.byd.* / "byd" adlı ve rehber/PBAP/bluetooth
     * ipuçlu yetkililer, bilinen yollarla YALNIZ OKUNUR. Herhangi bir hata → boş (sessiz düşüş).
     */
    fun loadBydProviderContacts(ctx: Context): List<PhoneContact> = runCatching {
        @Suppress("DEPRECATION")
        val providers = ctx.packageManager.queryContentProviders(null as String?, 0, 0).orEmpty()
        val candidates = providers.flatMap { pi ->
            pi.authority.orEmpty().split(';').filter { it.isNotBlank() }.map { it to pi.packageName.orEmpty() }
        }.filter { (auth, pkg) -> BydPhonebookProvider.isCandidate(auth, pkg) }
        for ((auth, _) in candidates) {
            for (path in BydPhonebookProvider.PATHS) {
                val uri = Uri.parse(if (path.isEmpty()) "content://$auth" else "content://$auth/$path")
                val rows = runCatching { ctx.contentResolver.query(uri, null, null, null, null)?.use(::readRows) }
                    .getOrNull().orEmpty()
                val contacts = BydPhonebookProvider.toContacts(rows)
                if (contacts.isNotEmpty()) {
                    Log.i(TAG, "BYD rehber sağlayıcısı okundu: $uri (${contacts.size} kişi)")
                    return@runCatching contacts
                }
            }
        }
        emptyList<PhoneContact>()
    }.getOrElse { Log.i(TAG, "BYD rehber sağlayıcısı yok/okunamadı: ${it.message}"); emptyList() }

    private fun readRows(c: Cursor): List<Pair<String?, String?>> {
        val (ni, pi) = BydPhonebookProvider.pickColumns(c.columnNames.toList()) ?: return emptyList()
        val rows = ArrayList<Pair<String?, String?>>()
        while (c.moveToNext() && rows.size < 5_000) {
            rows += runCatching { c.getString(ni) }.getOrNull() to runCatching { c.getString(pi) }.getOrNull()
        }
        return rows
    }

    /** Aracın (BYD) telefon uygulaması: başlatılabilir uygulamalar arasından [PhoneAppPicker] sezgisiyle. */
    fun findCarPhoneApp(ctx: Context): Intent? = runCatching {
        val pm = ctx.packageManager
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        val apps = pm.queryIntentActivities(main, PackageManager.MATCH_ALL).mapNotNull { ri ->
            val pkg = ri.activityInfo?.packageName ?: return@mapNotNull null
            pkg to runCatching { ri.loadLabel(pm).toString() }.getOrDefault("")
        }
        val pkg = PhoneAppPicker.pick(apps, self = ctx.packageName) ?: return@runCatching null
        pm.getLaunchIntentForPackage(pkg)
    }.getOrNull()

    fun openCarPhoneApp(ctx: Context): Boolean {
        val i = findCarPhoneApp(ctx) ?: return false
        return start(ctx, i)
    }

    enum class DialResult { CALLING, DIALER, FAILED }

    /**
     * Arar: CALL_PHONE izni varsa ACTION_CALL (doğrudan arama), yoksa / başarısızsa ACTION_DIAL (numara çeviricide
     * hazır numara; kullanıcı yeşil tuşa basar).
     */
    fun call(ctx: Context, number: String): DialResult {
        val clean = number.trim().filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
        if (clean.isEmpty()) return DialResult.FAILED
        val uri = Uri.fromParts("tel", clean, null)
        if (canCall(ctx) && start(ctx, Intent(Intent.ACTION_CALL, uri))) return DialResult.CALLING
        return if (start(ctx, Intent(Intent.ACTION_DIAL, uri))) DialResult.DIALER else DialResult.FAILED
    }

    /** Telecom'da süren arama var mı; READ_PHONE_STATE yoksa / desteklenmiyorsa null (bilinmiyor). */
    @android.annotation.SuppressLint("MissingPermission")
    fun inCall(ctx: Context): Boolean? {
        if (!canReadPhoneState(ctx)) return null
        return runCatching {
            val tm = ctx.getSystemService(TelecomManager::class.java) ?: return null
            tm.isInCall
        }.getOrNull()
    }

    private fun start(ctx: Context, intent: Intent): Boolean = try {
        ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    } catch (e: RuntimeException) {
        false
    }
}
