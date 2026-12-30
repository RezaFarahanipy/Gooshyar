package ir.gooshyar

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.PhoneLookup
import android.telephony.SmsManager

/* Contacts, calls and messages. */

internal fun Assistant.contacts(): List<Contact> {
    need(android.Manifest.permission.READ_CONTACTS)
    val out = mutableListOf<Contact>()
    context.contentResolver.query(Phone.CONTENT_URI, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER), null, null, null)?.use {
        while (it.moveToNext()) out.add(Contact(cleanName(it.getString(0) ?: continue), it.getString(1) ?: continue))
    }
    return out.distinctBy { it.name }
}

/** Finds one person for the spoken name, asking when several match. */
internal fun Assistant.person(name: String, then: (Contact) -> String): String {
    if (name.isBlank()) return ask("به چه کسی؟") { person(it, then) }
    // a person picked by hand for this spoken name wins
    prefs.getString("alias_$name", null)?.let { return then(Contact(it.substringBefore('|'), it.substringAfter('|'))) }
    val all = contacts()
    val exact = all.filter { it.name == name }
    val strong = exact.ifEmpty { all.filter { nameScore(name, it.name) == 2 } }
    val found = strong.ifEmpty { all.filter { nameScore(name, it.name) == 1 } }
    return when {
        found.isEmpty() -> {
            pickFor = name
            "«$name» را بین ${all.size} مخاطب پیدا نکردم. یک بار خودت انتخابش کن تا یادم بماند"
        }
        found.size == 1 && strong.isNotEmpty() -> then(found[0])
        found.size == 1 -> ask("منظورت ${found[0].name} است؟") { if (yes(it)) then(found[0]) else "باشه، اسم را دقیق‌تر بگو" }
        else -> {
            val some = found.take(4)
            ask("کدام؟ " + some.mapIndexed { i, c -> "${listOf("اولی", "دومی", "سومی", "چهارمی")[i]} ${context.name}" }.joinToString("، ")) { answer ->
                val i = listOf("اول", "دوم", "سوم", "چهارم").indexOfFirst { it in answer }
                if (i in some.indices) then(some[i]) else person(answer, then)
            }
        }
    }
}

internal fun Assistant.call(t: String): String {
    val name = t.split(' ').filterNot { it in setOf("زنگ", "بزن", "تماس", "بگیر", "شماره", "را", "به", "با", "رو", "لطفا", "یه") }.joinToString(" ")
    return person(name) { who ->
        fun dial(): String {
            need(android.Manifest.permission.CALL_PHONE)
            context.startActivity(Intent(Intent.ACTION_CALL, Uri.fromParts("tel", who.number, null)))
            return "در حال تماس با ${who.name}"
        }
        ask("با ${who.name} تماس بگیرم؟") { if (yes(it)) dial() else "تماس نگرفتم" }
    }
}

internal fun Assistant.sms(t: String): String {
    var rest = t.substringBefore(" که ").split(' ').filterNot { it in setOf("پیام", "پیامک", "اس", "ام", "بده", "بفرست", "بزن", "به", "برای", "لطفا", "یه") }.joinToString(" ")
    val after = if (" که " in t) t.substringAfter(" که ") else ""
    var body = ""
    if (" که " in t) body = after
    else {
        val all = contacts()
        val words = rest.split(' ')
        val count = (words.size downTo 1).firstOrNull { n ->
            val spoken = words.take(n).joinToString(" ")
            all.any { nameScore(spoken, it.name) > 0 }
        }
        if (count != null) { body = words.drop(count).joinToString(" "); rest = words.take(count).joinToString(" ") }
    }
    return person(rest) { who ->
        fun confirm(text: String) = ask("برای ${who.name} بنویسم: $text. بفرستم؟") {
            if (yes(it)) {
                need(android.Manifest.permission.SEND_SMS)
                val sm = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(SmsManager::class.java)
                    else @Suppress("DEPRECATION") SmsManager.getDefault()
                sm.sendMultipartTextMessage(who.number, null, sm.divideMessage(text), null, null)
                "پیام را فرستادم"
            } else "نفرستادم"
        }
        if (body.isBlank()) ask("متن پیام چیست؟") { confirm(it) } else confirm(body)
    }
}

// Only the "sms" build declares READ_SMS; the normal one opens the messaging app.
internal fun Assistant.readSms(): String {
    val declared = context.packageManager.getPackageInfo(context.packageName, android.content.pm.PackageManager.GET_PERMISSIONS)
        .requestedPermissions?.contains(android.Manifest.permission.READ_SMS) == true
    if (!declared) return open(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MESSAGING), "پیام‌ها را باز کردم")
    need(android.Manifest.permission.READ_SMS)
    val out = mutableListOf<String>()
    context.contentResolver.query(Uri.parse("content://sms/inbox"), arrayOf("address", "body"), null, null, "date DESC")?.use {
        while (out.size < 3 && it.moveToNext()) out.add("از ${it.getString(0) ?: "ناشناس"}: ${it.getString(1).orEmpty().take(200)}")
    }
    return if (out.isEmpty()) "پیامی نداری" else out.joinToString("\n")
}

internal fun Assistant.chatWith(service: String, name: String, text: String) = person(name) { who ->
    var n = who.number.filter { it.isDigit() || it == '+' }
    n = when { n.startsWith("+") -> n.drop(1); n.startsWith("00") -> n.drop(2); n.startsWith("0") -> "98" + n.drop(1); else -> n }
    val url = if (service == "telegram") "https://t.me/+$n?text=${Uri.encode(text)}"
        else "https://wa.me/$n?text=${Uri.encode(text)}"
    open(Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply { if (service == "telegram") setPackage("org.telegram.messenger") }, "گفتگوی ${who.name} باز شد. دکمه‌ی ارسال را بزن")
}

// Rubika and Bale have no link to a phone number, so the text is shared and the person picks the chat.
internal fun Assistant.shareTo(pkg: String, title: String, name: String, text: String) = open(Intent(Intent.ACTION_SEND)
    .setType("text/plain").setPackage(pkg).putExtra(Intent.EXTRA_TEXT, text), "$title باز شد. $name را انتخاب کن")
