package com.mytwin.screen

/**
 * Messenger and Instagram: their real layouts are not known yet, and guessing would store wrong
 * data. Save a masked layout from the phone, then replace this with a proper reader for each.
 */
object PendingScreenReader : ChatScreenReader {
    override fun read(root: ScreenNode): ReadResult =
        ReadResult.Unrecognized("No reader yet. Save a masked layout of an open chat.")
}
