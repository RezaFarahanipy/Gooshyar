package ir.gooshyar

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.Data
import android.telephony.SmsManager

/* Contacts, calls and messages. Read the standard Android contact fields instead of
   assuming every phone book stores a person's name in the same format. */

private data class ContactPerson(val key: String, val name: String, val numbers: List<Contact>) {
    val organization: String get() = numbers.map { it.organization }.firstOrNull { it.isNotBlank() }.orEmpty()
    val department: String get() = numbers.map { it.department }.firstOrNull { it.isNotBlank() }.orEmpty()
    val title: String get() = numbers.map { it.title }.firstOrNull { it.isNotBlank() }.orEmpty()
    val details: String get() = listOf(title, department, organization).filter { it.isNotBlank() }.distinct().joinToString("، ")
    val searchable: String get() = expandContactAbbreviations(listOf(name, title, department, organization).filter { it.isNotBlank() }.joinToString(" "))
    val spokenLabel: String get() = listOf(spokenContactName(name), details).filter { it.isNotBlank() }.joinToString("، ")
}

internal fun spokenContactName(value: String): String {
    val parts = normalize(value).split(' ').filter { it.isNotBlank() }
    if (parts.isEmpty()) return value
    val first = when (parts.first()) {
        "خ" -> "خانم"
        "آ" -> "آقا"
        "د" -> "دکتر"
        "م" -> "مهندس"
        else -> parts.first()
    }
    return (listOf(first) + parts.drop(1)).joinToString(" ")
}

private val contactDescriptorWords = setOf("واحد", "بخش", "اداره", "شرکت", "سازمان", "دفتر", "کارگاه", "کارخانه", "تیم")

internal fun normalizeContactQuery(value: String): String =
    expandContactAbbreviations(value).split(' ').filterNot { it in contactDescriptorWords }.joinToString(" ")

internal fun expandContactAbbreviations(value: String): String = normalize(value).split(' ').flatMap {
    when (it) {
        "خ" -> listOf("خ", "خانم")
        "آ" -> listOf("آ", "آقا")
        "د" -> listOf("د", "دکتر")
        "م" -> listOf("م", "مهندس")
        else -> listOf(it)
    }
}.joinToString(" ")

/** Keep each phone row. A contact with two numbers is still one person, not one arbitrary number. */
internal fun Assistant.contacts(): List<Contact> {
    need(android.Manifest.permission.READ_CONTACTS)
    val organizations = mutableMapOf<Long, Triple<String, String, String>>()
    context.contentResolver.query(
        Data.CONTENT_URI,
        arrayOf(Data.CONTACT_ID, Organization.COMPANY, Organization.DEPARTMENT, Organization.TITLE),
        Data.MIMETYPE + " = ?", arrayOf(Organization.CONTENT_ITEM_TYPE), null
    )?.use { cursor ->
        while (cursor.moveToNext()) {
            val id = cursor.getLong(0)
            val company = cursor.getString(1).orEmpty().trim()
            val department = cursor.getString(2).orEmpty().trim()
            val title = cursor.getString(3).orEmpty().trim()
            if (company.isNotBlank() || department.isNotBlank() || title.isNotBlank())
                organizations[id] = Triple(company, department, title)
        }
    }

    val out = mutableListOf<Contact>()
    context.contentResolver.query(
        Phone.CONTENT_URI,
        arrayOf(Phone.CONTACT_ID, Phone.DISPLAY_NAME, Phone.NUMBER, Phone.NORMALIZED_NUMBER, Phone.TYPE, Phone.LABEL),
        null, null, Phone.DISPLAY_NAME + " COLLATE LOCALIZED ASC"
    )?.use { cursor ->
        while (cursor.moveToNext()) {
            val id = cursor.getLong(0)
            val displayName = cleanName(cursor.getString(1).orEmpty())
            val number = cursor.getString(2).orEmpty().trim()
            if (displayName.isBlank() || number.isBlank()) continue
            val org = organizations[id] ?: Triple("", "", "")
            out.add(Contact(
                name = displayName,
                number = number,
                contactId = id,
                phoneType = cursor.getInt(4),
                phoneLabel = cursor.getString(5).orEmpty(),
                organization = org.first,
                department = org.second,
                title = org.third
            ))
        }
    }
    return out.distinctBy { it.contactId to normalize(it.number.filter { c -> c.isDigit() || c == '+' }) }
}

private fun List<Contact>.people(): List<ContactPerson> = groupBy {
    if (it.contactId >= 0) "id:${it.contactId}" else "name:${normalize(it.name)}"
}.map { (key, rows) ->
    ContactPerson(key, rows.first().name, rows.distinctBy { normalize(it.number) })
}.sortedBy { normalize(it.name) }

private fun Contact.phoneKind(context: android.content.Context): String =
    runCatching { Phone.getTypeLabel(context.resources, phoneType, phoneLabel).toString().trim() }
        .getOrDefault("").ifBlank { phoneLabel.trim() }

private fun ordinalIndex(answer: String, count: Int): Int? {
    val t = normalize(answer)
    val words = listOf(
        setOf("اول", "اولی", "یک", "یکی", "1"),
        setOf("دوم", "دومی", "دو", "دوتا", "2"),
        setOf("سوم", "سومی", "سه", "3"),
        setOf("چهارم", "چهارمی", "چهار", "4"),
        setOf("پنجم", "پنجمی", "پنج", "5")
    )
    return words.take(count).indexOfFirst { group -> group.any { it in t.split(' ') || t.contains(it) } }
        .takeIf { it >= 0 }
}

/** Resolve a single phone number after the person is known. */
private fun Assistant.numberFor(person: ContactPerson, then: (Contact) -> String): String {
    if (person.numbers.size == 1) return then(person.numbers.first())
    val choices = person.numbers.take(5)
    val labels = choices.mapIndexed { index, contact ->
        val kind = contact.phoneKind(context)
        if (kind.isBlank()) "شماره ${index + 1}" else kind
    }
    return ask(
        "برای ${person.spokenLabel} چند شماره ذخیره شده؛ کدام را بگیرم؟ " +
            choices.indices.joinToString("، ") { i -> "${listOf("اولی", "دومی", "سومی", "چهارمی", "پنجمی")[i]} ${labels[i]}" }
    ) { answer ->
        val byOrdinal = ordinalIndex(answer, choices.size)
        val byLabel = labels.indexOfFirst { it.isNotBlank() && normalize(it) in normalize(answer) }
        val index = byOrdinal ?: byLabel
        if (index != null && index in choices.indices) then(choices[index])
        else numberFor(person, then)
    }
}

/** Finds one person for the spoken name. Distinguishes people from phone-number rows. */
internal fun Assistant.person(name: String, then: (Contact) -> String): String {
    if (name.isBlank()) return ask("نام چه کسی را می‌خواهی؟") { person(it, then) }

    // User-created aliases remain an explicit override and may point to a selected number.
    prefs.getString("alias_$name", null)?.let {
        return then(Contact(it.substringBefore('|'), it.substringAfter('|')))
    }

    val all = contacts().people()
    val query = normalizeContactQuery(name)
    val exact = all.filter { normalize(it.name) == normalize(name) || nameScore(query, it.searchable) == 2 }
    val found = exact.ifEmpty { all.filter { nameScore(query, it.searchable) > 0 } }

    return when {
        found.isEmpty() -> {
            pickFor = name
            "«$name» را در دفترچه تلفن پیدا نکردم. می‌توانی یک بار مخاطب را انتخاب کنی تا این نام مستعار را به او وصل کنم"
        }
        found.size == 1 && exact.isNotEmpty() -> numberFor(found.first()) { then(it) }
        found.size == 1 -> ask("منظورت ${found.first().spokenLabel} است؟") {
            if (yes(it)) numberFor(found.first()) { then(it) } else "باشه، نام یا مشخصات دقیق‌تری بگو"
        }
        else -> {
            val some = found.take(5)
            ask("چند مخاطب مشابه پیدا کردم؛ کدام؟ " + some.mapIndexed { i, who ->
                "${listOf("اولی", "دومی", "سومی", "چهارمی", "پنجمی")[i]} ${who.spokenLabel}"
            }.joinToString("؛ ")) { answer ->
                val index = ordinalIndex(answer, some.size)
                if (index != null) numberFor(some[index]) { then(it) }
                else {
                    val chosen = some.firstOrNull { normalize(it.spokenLabel).contains(normalize(answer)) }
                    if (chosen != null) numberFor(chosen) { then(it) } else person(answer, then)
                }
            }
        }
    }
}

internal fun Assistant.dial(who: Contact): String = ask("با ${who.name} با شماره ${who.phoneKind(context).ifBlank { who.number }} تماس بگیرم؟") { answer ->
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

// Rubika and Bale have no direct phone-number link, so Android opens the share sheet.
internal fun Assistant.shareTo(pkg: String, title: String, name: String, text: String) = open(Intent(Intent.ACTION_SEND)
    .setType("text/plain").setPackage(pkg).putExtra(Intent.EXTRA_TEXT, text), "$title باز شد. $name را انتخاب کن")
