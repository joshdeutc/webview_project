package com.jo.notubeplayer

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.webkit.WebView

/**
 * WebView conçue pour rester active en arrière-plan (WebSockets / MQTT / E2EE Workers) :
 * empêche Chromium de mettre en pause la boucle d'événements JS et le compositeur
 * lorsque l'Activity passe en arrière-plan ou change de visibilité.
 */
class PersistentWebView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : WebView(context, attrs, defStyleAttr) {

    override fun onWindowVisibilityChanged(visibility: Int) {
        // Toujours signaler View.VISIBLE à Chromium pour éviter le gel du moteur Blink/JS.
        super.onWindowVisibilityChanged(View.VISIBLE)
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, View.VISIBLE)
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        // Garder le pipeline Chromium éveillé ; côté JS, Document.prototype.hasFocus()
        // retourne false en arrière-plan afin que Messenger déclenche ses notifications.
        super.onWindowFocusChanged(true)
    }
}
