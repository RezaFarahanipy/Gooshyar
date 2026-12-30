package ir.gooshyar

/** Thrown when an action needs a permission the app does not hold yet. */
class NeedsPermission(vararg val permissions: String) : RuntimeException()

/** Only a clear yes counts: every word must agree or be filler, so "صبر کن" or "نه" never pass. */
fun yes(t: String): Boolean {
    val agree = setOf("بله", "آره", "اره", "بفرست", "بفرستش", "حتما", "باشه", "اوکی", "تایید", "بگیر", "بزن")
    val filler = setOf("کن", "پاک", "لطفا", "دیگه", "جان", "آقا", "زنگ", "تماس")
    val w = t.split(' ')
    return w.any { it in agree } && w.all { it in agree || it in filler }
}
