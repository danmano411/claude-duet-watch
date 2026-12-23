package app.duetwatch.shared

import java.text.Normalizer
import java.util.Locale

/** One-tap replies. [openOnPhone]: a label was dropped, and one chip leads to the phone instead. */
data class Chips(val labels: List<String>, val openOnPhone: Boolean)

internal const val MAX_CHIPS = 3

/** 1 to 3 labels of at most 25 characters, and no head. */
fun chips(block: Block): Chips? {
    val labels = block.items
    if (block.head.isNotEmpty() || labels.size !in 1..MAX_CHIPS || labels.any { it.length > 25 }) return null
    val safe = labels.filterNot(::isGoAhead)
    return Chips(safe, openOnPhone = safe.size < labels.size)
}

/** Anywhere in a label, as a whole word, these let the assistant act. The last ones are yes in other languages. */
private val GO_AHEADS = (
    "yes yep yeah yup yea ya yah aye y ok okay k kk sure fine alright confirm confirmed proceed approve approved " +
        "accept accepted agree agreed affirmative absolutely definitely lgtm send pay buy order book purchase " +
        "delete remove erase cancel share post publish submit transfer enable disable allow " +
        "authorize authorise authorized authorised charge checkout discard trash forward subscribe unsubscribe " +
        "continue sounds looks works perfect great correct exactly deal " +
        "si oui ja da hai sim"
    ).split(' ').toSet()

/** These do so only as the first word: "Call Sam" acts, "Phone call" is a choice. */
private val ORDERS = (
    "turn switch set start stop run call text message email mail reply answer move add make create write change edit " +
        "rename replace clear reset empty lock unlock open close install uninstall update upgrade merge deploy archive " +
        "invite schedule reschedule arrange reserve block unblock mute unmute sign log drop use apply let"
    ).split(' ').toSet()

private val PHRASES = listOf(
    "go ahead", "go on", "go for it", "do it", "do that", "do this", "do so", "please do", "i do", "all good", "check out", "ship it",
)

/** Politeness in front of a go-ahead does not make it something else. */
private val PADDING = "please pls plz just and then now so well oh um i you can could lets".split(' ').toSet()

private val INVISIBLE = Regex("\\p{Cf}") // zero-width characters, marks that turn the text around, hidden tags
private val UNSEEN = Regex("[\\p{M}'’]") // accents, apostrophes
private val STRETCHED = Regex("(.)\\1{2,}") // "yesss"
private val WORD = Regex("[a-z0-9]+")

/**
 * Whether a tap on [label] could read as permission. The label is Duet's text and the tap sends it
 * to an assistant that can act for the user, so what cannot be read for sure counts as permission.
 *
 * ponytail: a word list in English, so not every way to say yes is in it; symbols standing in for
 * letters ("ye$") get through. The note to Duet is the other half: it is told not to ask for a
 * go-ahead there at all.
 */
fun isGoAhead(label: String): Boolean {
    if (INVISIBLE in label) return true // what is seen is not what is sent
    // NFKD folds full-width and styled letters into plain ones and splits off accents.
    val plain = Normalizer.normalize(label, Normalizer.Form.NFKD).replace(UNSEEN, "").lowercase(Locale.ROOT).replace('0', 'o').replace(STRETCHED, "$1")
    if (plain.any { it.isLetter() && it !in 'a'..'z' }) return true // a letter from elsewhere can pass for ours
    var words = WORD.findAll(plain).map { it.value }.toList()
    if (words.size > 1 && words.all { it.length == 1 }) words = listOf(words.joinToString("")) // "O.K.", "y e s"
    val asked = words.dropWhile { it in PADDING }
    // Nothing but padding ("now"), or no words at all ("👍"): no sign that it is not a yes.
    if (asked.isEmpty() || asked == listOf("go") || asked[0] in ORDERS) return true
    val said = words.joinToString(" ", " ", " ")
    return words.any { it in GO_AHEADS } || PHRASES.any { " $it " in said }
}
