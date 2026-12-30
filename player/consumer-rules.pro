# The bundled FFmpeg decoder, from Media3 1.11.1's decoder_ffmpeg/proguard-rules.txt.

# Native method names must survive.
-keep,includedescriptorclasses class androidx.media3.decoder.ffmpeg.** {
    native <methods>;
}

# Called from native code.
-keep,includedescriptorclasses class androidx.media3.decoder.ffmpeg.FfmpegAudioDecoder {
  private java.nio.ByteBuffer growOutputBuffer(androidx.media3.decoder.SimpleDecoderOutputBuffer, int);
}

# Native Dolby Vision RPU conversion bridge.
-keep,includedescriptorclasses class dev.octave.player.DolbyVisionRpuNative {
    native <methods>;
}
