package com.sam.cinema.player

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.mkv.SamMatroskaExtractor
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleParser

/** Standard Media3 extractors, except MKV uses [SamMatroskaExtractor] (fixes seeking in re-muxed files). */
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
class SamExtractors : ExtractorsFactory {
    private val base = DefaultExtractorsFactory()
    private var parserFactory: SubtitleParser.Factory = DefaultSubtitleParserFactory()
    private var transcoding = true

    override fun experimentalSetTextTrackTranscodingEnabled(enabled: Boolean): ExtractorsFactory {
        transcoding = enabled; base.experimentalSetTextTrackTranscodingEnabled(enabled); return this
    }

    override fun setSubtitleParserFactory(factory: SubtitleParser.Factory): ExtractorsFactory {
        parserFactory = factory; base.setSubtitleParserFactory(factory); return this
    }

    override fun createExtractors(): Array<Extractor> = swap(base.createExtractors())

    override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> =
        swap(base.createExtractors(uri, responseHeaders))

    private fun swap(list: Array<Extractor>): Array<Extractor> = Array(list.size) { i ->
        if (list[i] is MatroskaExtractor)
            SamMatroskaExtractor(parserFactory, if (transcoding) 0 else MatroskaExtractor.FLAG_EMIT_RAW_SUBTITLE_DATA)
        else list[i]
    }
}
