package com.demo.opencv.AI

/**
 * Asked to confirm an SOS: the Finish screen's Look Left-Up, or a critical Quick chat phrase. The app
 * shows "Call for emergency help now?" on the Yes/No screen and only calls on a YES, so an SOS always
 * takes two deliberate looks and never comes from closing the eyes.
 */
fun interface SosRequester {
    fun requestSos(sentence: String?)
}
