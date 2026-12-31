package ir.gooshyar

/** Runs a parsed everyday command. */
fun Assistant.run(command: Command, t: String): String = when (command.kind) {
    "timer" -> timer(t)
    "alarm" -> alarm(t)
    "call" -> person(command.words.joinToString(" ")) { dial(it) }
    else -> {
        val all = contacts()
        val (name, body) = splitMessage(command.words) { said ->
            prefs.contains("alias_$said") || all.any { nameScore(said, it.name) > 0 }
        }
        person(name) { who -> send(command.app, who, body) }
    }
}
