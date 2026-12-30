package dev.octave.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererCapabilities

/**
 * Media3 1.11.1 workaround: Media3 selects a Dolby Vision decoder even when it does not list the stream's profile
 * (for example, profile 7 on a profile 5 decoder), which can render wrong colors. This rejects such streams so the
 * player fails as unable to decode instead.
 */
@OptIn(UnstableApi::class)
internal class DolbyVisionGuard(renderer: Renderer, private val decoders: Decoders) : ForwardingRenderer(renderer) {
    override fun getCapabilities(): RendererCapabilities = Guarded(super.getCapabilities())

    private inner class Guarded(private val inner: RendererCapabilities) : RendererCapabilities {
        override fun supportsFormat(format: Format): Int {
            if (decoders.wouldMiscolour(format)) return RendererCapabilities.create(C.FORMAT_UNSUPPORTED_SUBTYPE)
            return inner.supportsFormat(format)
        }

        override fun getName(): String = inner.name

        override fun getTrackType(): Int = inner.trackType

        override fun supportsMixedMimeTypeAdaptation(): Int = inner.supportsMixedMimeTypeAdaptation()

        override fun setListener(listener: RendererCapabilities.Listener) = inner.setListener(listener)

        override fun clearListener() = inner.clearListener()
    }
}
