package org.openfactor.app

/** What went wrong, in one line, and what it means for the person. [who] is the provider's name. */
internal fun AiProblem.title(who: String): String = when (this) {
    AiProblem.KEY -> "$who refused the key"
    AiProblem.CREDIT -> "No credit left"
    AiProblem.LIMIT -> "Too many requests"
    AiProblem.MODEL -> "This model is gone"
    AiProblem.BLIND -> "This model can’t see photos"
    AiProblem.BUSY -> "$who is having trouble"
    AiProblem.OFFLINE -> "Couldn’t reach $who"
    AiProblem.SLOW -> "$who took too long"
    AiProblem.REFUSED -> "$who wouldn’t answer"
    AiProblem.UNREADABLE -> "The answer made no sense"
    AiProblem.LOST_KEY -> "The key is gone"
    AiProblem.STOPPED -> "Stopped"
}

internal fun AiProblem.detail(who: String): String = when (this) {
    AiProblem.KEY -> "It may have been deleted there, or copied without its end."
    AiProblem.CREDIT -> "Add credit or raise the spending limit in your $who account."
    AiProblem.LIMIT -> "Your $who account allows only so many for now. Wait a minute."
    AiProblem.MODEL -> "$who no longer offers it to this key. Choose another."
    AiProblem.BLIND -> "Choose another one, or describe the meal instead."
    AiProblem.BUSY -> "The problem is on their side."
    AiProblem.OFFLINE -> "Check the connection."
    AiProblem.SLOW -> "Nothing came back in time."
    AiProblem.REFUSED -> "It declined this one. Search for the foods instead."
    AiProblem.UNREADABLE -> "It wasn’t a list of foods. Another model may do better."
    AiProblem.LOST_KEY -> "This phone can’t read it any more. Paste it again."
    AiProblem.STOPPED -> ""
}

/** Solved on the page where the key and the model are, not by asking again. */
internal val AiProblem.inSettings: Boolean get() = this in setOf(AiProblem.KEY, AiProblem.MODEL, AiProblem.BLIND, AiProblem.LOST_KEY)
