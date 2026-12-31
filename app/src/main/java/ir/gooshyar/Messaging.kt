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
            ask("کدام؟ " + some.mapIndexed { i, who -> "${listOf("اولی", "دومی", "سومی", "چهارمی")[i]} ${who.name}" }.joinToString("، ")) { answer ->
                val i = listOf("اول", "دوم", "سوم", "چهارم").indexOfFirst { it in answer }
                if (i in some.indices) then(some[i]) else person(answer, then)
            }
        }
    }
}

internal fun Assistant.dial(who: Contact): String = ask("با ${who.name} تماس بگیرم؟") { answer ->
    if (!yes(answer)) "تماس نگرفتم" else {
        need(android.Manifest.permission.CALL_PHONE)
        context.startActivity(Intent(Intent.ACTION_CALL, Uri.fromParts("tel", who.number, null)))
        "در حال تماس با ${who.name}"
    }
}

internal fun Assistant.send(app: String, who: Contact, text: String): String = when {
    text.isBlank() -> ask("متن پیام چیست؟") { send(app, who, it) }
    app == "telegram" || app == "whatsapp" -> openChat(app, who, text)
    app == "rubika" -> shareTo("ir.resaneh1.iptv", "روبیکا", who.name, text)
    app == "bale" -> shareTo("ir.nasim", "بله", who.name, text)
    else -> ask("برای ${who.name} بنویسم: $text. بفرستم؟") {
        if (yes(it)) {
            need(android.Manifest.permission.SEND_SMS)
            val sm = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(SmsManager::class.java)
                else @Suppress("DEPRECATION") SmsManager.getDefault()
            sm.sendMultipartTextMessage(who.number, null, sm.divideMessage(text), null, null)
            "پیام را فرستادم"
        } else "نفرستادم"
    }
}

internal fun Assistant.call(t: String): String = run(Command("call", words = t.split(' ')), t)

internal fun Assistant.sms(t: String): String = run(Command("message", words = t.split(' ')), t)

internal fun Assistant.chatWith(service: String, name: String, text: String) = person(name) { openChat(service, it, text) }

internal fun Assistant.openChat(service: String, who: Contact, text: String): String {
    var n = who.number.filter { it.isDigit() || it == '+' }
    n = when { n.startsWith("+") -> n.drop(1); n.startsWith("00") -> n.drop(2); n.startsWith("0") -> "98" + n.drop(1); else -> n }
    val url = if (service == "telegram") "https://t.me/+$n?text=${Uri.encode(text)}" else "https://wa.me/$n?text=${Uri.encode(text)}"
    return open(Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply { if (service == "telegram") setPackage("org.telegram.messenger") },
        "گفتگوی ${who.name} باز شد. دکمه‌ی ارسال را بزن")
}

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

// Rubika and Bale have no link to a phone number, so the text is shared and the person picks the chat.
internal fun Assistant.shareTo(pkg: String, title: String, name: String, text: String) = open(Intent(Intent.ACTION_SEND)
    .setType("text/plain").setPackage(pkg).putExtra(Intent.EXTRA_TEXT, text), "$title باز شد. $name را انتخاب کن")
