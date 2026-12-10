package dev.octave.tv.ui.theme

import androidx.compose.ui.graphics.Color
import dev.octave.design.TvDarkTokens

// The tones a title's screens take from its colour: one ambient row of the design's tokens per bin, and the neutral
// row. The generated tokens have no list by bin, so this table names each row; it reads the tones from the tokens.
data class AmbientRow(
    val ground: Color,
    val wash: Color,
    val control: Color,
    val raised: Color,
    val scrim: Color,
    val stage: Color,
    val band: Color,
)

fun ambientRow(tokens: TvDarkTokens, colour: TitleColour): AmbientRow = when (colour) {
    TitleColour.Neutral -> neutralRow(tokens)
    is TitleColour.Hue -> hueRow(tokens, colour.bin)
}

private fun neutralRow(tokens: TvDarkTokens) = AmbientRow(
    ground = tokenColor(tokens.refColorAmbientNeutralGround),
    wash = tokenColor(tokens.refColorAmbientNeutralWash),
    control = tokenColor(tokens.refColorAmbientNeutralControl),
    raised = tokenColor(tokens.refColorAmbientNeutralRaised),
    scrim = tokenColor(tokens.refColorAmbientNeutralScrim, tokens.refColorAmbientNeutralScrimAlpha),
    stage = tokenColor(tokens.refColorAmbientNeutralStage, tokens.refColorAmbientNeutralStageAlpha),
    band = tokenColor(tokens.refColorAmbientNeutralBand, tokens.refColorAmbientNeutralBandAlpha),
)

private fun hueRow(tokens: TvDarkTokens, bin: Int): AmbientRow = when (bin) {
    0 -> AmbientRow(
        ground = tokenColor(tokens.refColorAmbient0Ground),
        wash = tokenColor(tokens.refColorAmbient0Wash),
        control = tokenColor(tokens.refColorAmbient0Control),
        raised = tokenColor(tokens.refColorAmbient0Raised),
        scrim = tokenColor(tokens.refColorAmbient0Scrim, tokens.refColorAmbient0ScrimAlpha),
        stage = tokenColor(tokens.refColorAmbient0Stage, tokens.refColorAmbient0StageAlpha),
        band = tokenColor(tokens.refColorAmbient0Band, tokens.refColorAmbient0BandAlpha),
    )
    1 -> AmbientRow(
        ground = tokenColor(tokens.refColorAmbient1Ground),
        wash = tokenColor(tokens.refColorAmbient1Wash),
        control = tokenColor(tokens.refColorAmbient1Control),
        raised = tokenColor(tokens.refColorAmbient1Raised),
        scrim = tokenColor(tokens.refColorAmbient1Scrim, tokens.refColorAmbient1ScrimAlpha),
        stage = tokenColor(tokens.refColorAmbient1Stage, tokens.refColorAmbient1StageAlpha),
        band = tokenColor(tokens.refColorAmbient1Band, tokens.refColorAmbient1BandAlpha),
    )
    2 -> AmbientRow(
        ground = tokenColor(tokens.refColorAmbient2Ground),
        wash = tokenColor(tokens.refColorAmbient2Wash),
        control = tokenColor(tokens.refColorAmbient2Control),
        raised = tokenColor(tokens.refColorAmbient2Raised),
        scrim = tokenColor(tokens.refColorAmbient2Scrim, tokens.refColorAmbient2ScrimAlpha),
        stage = tokenColor(tokens.refColorAmbient2Stage, tokens.refColorAmbient2StageAlpha),
        band = tokenColor(tokens.refColorAmbient2Band, tokens.refColorAmbient2BandAlpha),
    )
    3 -> AmbientRow(
        ground = tokenColor(tokens.refColorAmbient3Ground),
        wash = tokenColor(tokens.refColorAmbient3Wash),
        control = tokenColor(tokens.refColorAmbient3Control),
        raised = tokenColor(tokens.refColorAmbient3Raised),
        scrim = tokenColor(tokens.refColorAmbient3Scrim, tokens.refColorAmbient3ScrimAlpha),
        stage = tokenColor(tokens.refColorAmbient3Stage, tokens.refColorAmbient3StageAlpha),
        band = tokenColor(tokens.refColorAmbient3Band, tokens.refColorAmbient3BandAlpha),
    )
    4 -> AmbientRow(
        ground = tokenColor(tokens.refColorAmbient4Ground),
        wash = tokenColor(tokens.refColorAmbient4Wash),
        control = tokenColor(tokens.refColorAmbient4Control),
        raised = tokenColor(tokens.refColorAmbient4Raised),
        scrim = tokenColor(tokens.refColorAmbient4Scrim, tokens.refColorAmbient4ScrimAlpha),
        stage = tokenColor(tokens.refColorAmbient4Stage, tokens.refColorAmbient4StageAlpha),
        band = tokenColor(tokens.refColorAmbient4Band, tokens.refColorAmbient4BandAlpha),
    )
    5 -> AmbientRow(
        ground = tokenColor(tokens.refColorAmbient5Ground),
        wash = tokenColor(tokens.refColorAmbient5Wash),
        control = tokenColor(tokens.refColorAmbient5Control),
        raised = tokenColor(tokens.refColorAmbient5Raised),
        scrim = tokenColor(tokens.refColorAmbient5Scrim, tokens.refColorAmbient5ScrimAlpha),
        stage = tokenColor(tokens.refColorAmbient5Stage, tokens.refColorAmbient5StageAlpha),
        band = tokenColor(tokens.refColorAmbient5Band, tokens.refColorAmbient5BandAlpha),
    )
    6 -> AmbientRow(
        ground = tokenColor(tokens.refColorAmbient6Ground),
        wash = tokenColor(tokens.refColorAmbient6Wash),
        control = tokenColor(tokens.refColorAmbient6Control),
        raised = tokenColor(tokens.refColorAmbient6Raised),
        scrim = tokenColor(tokens.refColorAmbient6Scrim, tokens.refColorAmbient6ScrimAlpha),
        stage = tokenColor(tokens.refColorAmbient6Stage, tokens.refColorAmbient6StageAlpha),
        band = tokenColor(tokens.refColorAmbient6Band, tokens.refColorAmbient6BandAlpha),
    )
    7 -> AmbientRow(
        ground = tokenColor(tokens.refColorAmbient7Ground),
        wash = tokenColor(tokens.refColorAmbient7Wash),
        control = tokenColor(tokens.refColorAmbient7Control),
        raised = tokenColor(tokens.refColorAmbient7Raised),
        scrim = tokenColor(tokens.refColorAmbient7Scrim, tokens.refColorAmbient7ScrimAlpha),
        stage = tokenColor(tokens.refColorAmbient7Stage, tokens.refColorAmbient7StageAlpha),
        band = tokenColor(tokens.refColorAmbient7Band, tokens.refColorAmbient7BandAlpha),
    )
    8 -> AmbientRow(
        ground = tokenColor(tokens.refColorAmbient8Ground),
        wash = tokenColor(tokens.refColorAmbient8Wash),
        control = tokenColor(tokens.refColorAmbient8Control),
        raised = tokenColor(tokens.refColorAmbient8Raised),
        scrim = tokenColor(tokens.refColorAmbient8Scrim, tokens.refColorAmbient8ScrimAlpha),
        stage = tokenColor(tokens.refColorAmbient8Stage, tokens.refColorAmbient8StageAlpha),
        band = tokenColor(tokens.refColorAmbient8Band, tokens.refColorAmbient8BandAlpha),
    )
    9 -> AmbientRow(
        ground = tokenColor(tokens.refColorAmbient9Ground),
        wash = tokenColor(tokens.refColorAmbient9Wash),
        control = tokenColor(tokens.refColorAmbient9Control),
        raised = tokenColor(tokens.refColorAmbient9Raised),
        scrim = tokenColor(tokens.refColorAmbient9Scrim, tokens.refColorAmbient9ScrimAlpha),
        stage = tokenColor(tokens.refColorAmbient9Stage, tokens.refColorAmbient9StageAlpha),
        band = tokenColor(tokens.refColorAmbient9Band, tokens.refColorAmbient9BandAlpha),
    )
    10 -> AmbientRow(
        ground = tokenColor(tokens.refColorAmbient10Ground),
        wash = tokenColor(tokens.refColorAmbient10Wash),
        control = tokenColor(tokens.refColorAmbient10Control),
        raised = tokenColor(tokens.refColorAmbient10Raised),
        scrim = tokenColor(tokens.refColorAmbient10Scrim, tokens.refColorAmbient10ScrimAlpha),
        stage = tokenColor(tokens.refColorAmbient10Stage, tokens.refColorAmbient10StageAlpha),
        band = tokenColor(tokens.refColorAmbient10Band, tokens.refColorAmbient10BandAlpha),
    )
    11 -> AmbientRow(
        ground = tokenColor(tokens.refColorAmbient11Ground),
        wash = tokenColor(tokens.refColorAmbient11Wash),
        control = tokenColor(tokens.refColorAmbient11Control),
        raised = tokenColor(tokens.refColorAmbient11Raised),
        scrim = tokenColor(tokens.refColorAmbient11Scrim, tokens.refColorAmbient11ScrimAlpha),
        stage = tokenColor(tokens.refColorAmbient11Stage, tokens.refColorAmbient11StageAlpha),
        band = tokenColor(tokens.refColorAmbient11Band, tokens.refColorAmbient11BandAlpha),
    )
    12 -> AmbientRow(
        ground = tokenColor(tokens.refColorAmbient12Ground),
        wash = tokenColor(tokens.refColorAmbient12Wash),
        control = tokenColor(tokens.refColorAmbient12Control),
        raised = tokenColor(tokens.refColorAmbient12Raised),
        scrim = tokenColor(tokens.refColorAmbient12Scrim, tokens.refColorAmbient12ScrimAlpha),
        stage = tokenColor(tokens.refColorAmbient12Stage, tokens.refColorAmbient12StageAlpha),
        band = tokenColor(tokens.refColorAmbient12Band, tokens.refColorAmbient12BandAlpha),
    )
    13 -> AmbientRow(
        ground = tokenColor(tokens.refColorAmbient13Ground),
        wash = tokenColor(tokens.refColorAmbient13Wash),
        control = tokenColor(tokens.refColorAmbient13Control),
        raised = tokenColor(tokens.refColorAmbient13Raised),
        scrim = tokenColor(tokens.refColorAmbient13Scrim, tokens.refColorAmbient13ScrimAlpha),
        stage = tokenColor(tokens.refColorAmbient13Stage, tokens.refColorAmbient13StageAlpha),
        band = tokenColor(tokens.refColorAmbient13Band, tokens.refColorAmbient13BandAlpha),
    )
    14 -> AmbientRow(
        ground = tokenColor(tokens.refColorAmbient14Ground),
        wash = tokenColor(tokens.refColorAmbient14Wash),
        control = tokenColor(tokens.refColorAmbient14Control),
        raised = tokenColor(tokens.refColorAmbient14Raised),
        scrim = tokenColor(tokens.refColorAmbient14Scrim, tokens.refColorAmbient14ScrimAlpha),
        stage = tokenColor(tokens.refColorAmbient14Stage, tokens.refColorAmbient14StageAlpha),
        band = tokenColor(tokens.refColorAmbient14Band, tokens.refColorAmbient14BandAlpha),
    )
    15 -> AmbientRow(
        ground = tokenColor(tokens.refColorAmbient15Ground),
        wash = tokenColor(tokens.refColorAmbient15Wash),
        control = tokenColor(tokens.refColorAmbient15Control),
        raised = tokenColor(tokens.refColorAmbient15Raised),
        scrim = tokenColor(tokens.refColorAmbient15Scrim, tokens.refColorAmbient15ScrimAlpha),
        stage = tokenColor(tokens.refColorAmbient15Stage, tokens.refColorAmbient15StageAlpha),
        band = tokenColor(tokens.refColorAmbient15Band, tokens.refColorAmbient15BandAlpha),
    )
    16 -> AmbientRow(
        ground = tokenColor(tokens.refColorAmbient16Ground),
        wash = tokenColor(tokens.refColorAmbient16Wash),
        control = tokenColor(tokens.refColorAmbient16Control),
        raised = tokenColor(tokens.refColorAmbient16Raised),
        scrim = tokenColor(tokens.refColorAmbient16Scrim, tokens.refColorAmbient16ScrimAlpha),
        stage = tokenColor(tokens.refColorAmbient16Stage, tokens.refColorAmbient16StageAlpha),
        band = tokenColor(tokens.refColorAmbient16Band, tokens.refColorAmbient16BandAlpha),
    )
    17 -> AmbientRow(
        ground = tokenColor(tokens.refColorAmbient17Ground),
        wash = tokenColor(tokens.refColorAmbient17Wash),
        control = tokenColor(tokens.refColorAmbient17Control),
        raised = tokenColor(tokens.refColorAmbient17Raised),
        scrim = tokenColor(tokens.refColorAmbient17Scrim, tokens.refColorAmbient17ScrimAlpha),
        stage = tokenColor(tokens.refColorAmbient17Stage, tokens.refColorAmbient17StageAlpha),
        band = tokenColor(tokens.refColorAmbient17Band, tokens.refColorAmbient17BandAlpha),
    )
    18 -> AmbientRow(
        ground = tokenColor(tokens.refColorAmbient18Ground),
        wash = tokenColor(tokens.refColorAmbient18Wash),
        control = tokenColor(tokens.refColorAmbient18Control),
        raised = tokenColor(tokens.refColorAmbient18Raised),
        scrim = tokenColor(tokens.refColorAmbient18Scrim, tokens.refColorAmbient18ScrimAlpha),
        stage = tokenColor(tokens.refColorAmbient18Stage, tokens.refColorAmbient18StageAlpha),
        band = tokenColor(tokens.refColorAmbient18Band, tokens.refColorAmbient18BandAlpha),
    )
    19 -> AmbientRow(
        ground = tokenColor(tokens.refColorAmbient19Ground),
        wash = tokenColor(tokens.refColorAmbient19Wash),
        control = tokenColor(tokens.refColorAmbient19Control),
        raised = tokenColor(tokens.refColorAmbient19Raised),
        scrim = tokenColor(tokens.refColorAmbient19Scrim, tokens.refColorAmbient19ScrimAlpha),
        stage = tokenColor(tokens.refColorAmbient19Stage, tokens.refColorAmbient19StageAlpha),
        band = tokenColor(tokens.refColorAmbient19Band, tokens.refColorAmbient19BandAlpha),
    )
    20 -> AmbientRow(
        ground = tokenColor(tokens.refColorAmbient20Ground),
        wash = tokenColor(tokens.refColorAmbient20Wash),
        control = tokenColor(tokens.refColorAmbient20Control),
        raised = tokenColor(tokens.refColorAmbient20Raised),
        scrim = tokenColor(tokens.refColorAmbient20Scrim, tokens.refColorAmbient20ScrimAlpha),
        stage = tokenColor(tokens.refColorAmbient20Stage, tokens.refColorAmbient20StageAlpha),
        band = tokenColor(tokens.refColorAmbient20Band, tokens.refColorAmbient20BandAlpha),
    )
    21 -> AmbientRow(
        ground = tokenColor(tokens.refColorAmbient21Ground),
        wash = tokenColor(tokens.refColorAmbient21Wash),
        control = tokenColor(tokens.refColorAmbient21Control),
        raised = tokenColor(tokens.refColorAmbient21Raised),
        scrim = tokenColor(tokens.refColorAmbient21Scrim, tokens.refColorAmbient21ScrimAlpha),
        stage = tokenColor(tokens.refColorAmbient21Stage, tokens.refColorAmbient21StageAlpha),
        band = tokenColor(tokens.refColorAmbient21Band, tokens.refColorAmbient21BandAlpha),
    )
    22 -> AmbientRow(
        ground = tokenColor(tokens.refColorAmbient22Ground),
        wash = tokenColor(tokens.refColorAmbient22Wash),
        control = tokenColor(tokens.refColorAmbient22Control),
        raised = tokenColor(tokens.refColorAmbient22Raised),
        scrim = tokenColor(tokens.refColorAmbient22Scrim, tokens.refColorAmbient22ScrimAlpha),
        stage = tokenColor(tokens.refColorAmbient22Stage, tokens.refColorAmbient22StageAlpha),
        band = tokenColor(tokens.refColorAmbient22Band, tokens.refColorAmbient22BandAlpha),
    )
    23 -> AmbientRow(
        ground = tokenColor(tokens.refColorAmbient23Ground),
        wash = tokenColor(tokens.refColorAmbient23Wash),
        control = tokenColor(tokens.refColorAmbient23Control),
        raised = tokenColor(tokens.refColorAmbient23Raised),
        scrim = tokenColor(tokens.refColorAmbient23Scrim, tokens.refColorAmbient23ScrimAlpha),
        stage = tokenColor(tokens.refColorAmbient23Stage, tokens.refColorAmbient23StageAlpha),
        band = tokenColor(tokens.refColorAmbient23Band, tokens.refColorAmbient23BandAlpha),
    )
    else -> error("no ambient row for bin $bin")
}
