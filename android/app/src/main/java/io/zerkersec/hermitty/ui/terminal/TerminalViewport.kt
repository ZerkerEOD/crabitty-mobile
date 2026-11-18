package io.zerkersec.hermitty.ui.terminal

import android.content.Context
import android.view.ViewGroup
import android.widget.FrameLayout
import io.zerkersec.hermitty.core.RenderSurface

/**
 * The terminal's platform views (mobile.md 14.1): the [TerminalSurfaceView] with the
 * [TerminalInputView] layered over it at the same size, hosted by Compose in an
 * `AndroidView`. [bind] connects both to a [TerminalController]. There is no unbind: the controller (in the
 * view model) outlives the views, and a view that goes away must still report its surface
 * loss to it.
 */
class TerminalViewport(context: Context) : FrameLayout(context) {
    val surfaceView = TerminalSurfaceView(context)
    val inputView = TerminalInputView(context)

    init {
        val full = { LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT) }
        addView(surfaceView, full())
        addView(inputView, full())
    }

    fun bind(controller: TerminalController) {
        inputView.controller = controller
        surfaceView.listener = object : TerminalSurfaceView.Listener {
            override fun onSurfaceAvailable(surface: RenderSurface) = controller.surfaceAvailable(surface)
            override fun onSurfaceLost(surface: RenderSurface) = controller.surfaceLost(surface)
            override fun onSurfaceFailed(error: Throwable) = controller.surfaceFailed(error)
        }
    }

    fun setRenderVisible(visible: Boolean) = surfaceView.setRenderVisible(visible)
}
