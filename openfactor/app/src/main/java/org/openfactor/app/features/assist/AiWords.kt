package org.openfactor.app

/**
 * What went wrong, said to somebody who has never heard of a model or a server. No company is named here, except where
 * its account is the only place to put it right.
 */
internal val AiProblem.title: String get() = when (this) {
    AiProblem.KEY -> "The key didn’t work"
    AiProblem.CREDIT -> "No credit left"
    AiProblem.LIMIT -> "Too many at once"
    AiProblem.MODEL -> "No longer offered"
    AiProblem.BLIND -> "This AI can’t see photos"
    AiProblem.BUSY -> "It isn’t working right now"
    AiProblem.OFFLINE -> "Couldn’t connect"
    AiProblem.SLOW -> "It took too long"
    AiProblem.REFUSED -> "It couldn’t read this one"
    AiProblem.UNREADABLE -> "That didn’t work"
    AiProblem.LOST_KEY -> "The key is gone"
    AiProblem.STOPPED -> "Stopped"
}

/** [account] is where the person's credit is. */
internal fun AiProblem.detail(account: String): String = when (this) {
    AiProblem.KEY -> "It may have been deleted, or copied without its end."
    AiProblem.CREDIT -> if (account.isEmpty()) "Add credit to your account." else "Add credit to your $account account."
    AiProblem.LIMIT -> "Wait a minute, then try again."
    AiProblem.MODEL, AiProblem.BLIND -> "Choose another AI."
    AiProblem.BUSY -> "Try again in a few minutes."
    AiProblem.OFFLINE -> "Check your internet."
    AiProblem.SLOW, AiProblem.UNREADABLE -> "Try again."
    AiProblem.REFUSED -> "Try again, or add it yourself."
    AiProblem.LOST_KEY -> "Paste your key again."
    AiProblem.STOPPED -> ""
}

/** Solved on the page where the key is, not by asking again. */
internal val AiProblem.inSettings: Boolean get() = this in setOf(AiProblem.KEY, AiProblem.MODEL, AiProblem.BLIND, AiProblem.LOST_KEY)
