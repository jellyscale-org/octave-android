package dev.octave.contract

import kotlinx.serialization.Serializable

@Serializable
data class ApplyTitleMatchRequest(
    val matchVersion: String,
    val provider: String? = null,
    val providerId: String,
)

@Serializable
data class AudioCapability(
    val codec: String,
    val maxChannels: Int,
)

// One playable entry of an audio track in a stream that sends its sound apart from its picture.
@Serializable
data class AudioHLSRendition(
    val channels: Int,
    val codec: String,
    val groupId: String,
    val hlsRenditionId: String,
    val name: String,
)

@Serializable
data class BitmapCanvas(
    val height: Int,
    val width: Int,
)

@Serializable
data class BitmapCue(
    val endMs: Int,
    val forced: Boolean,
    val objects: List<BitmapObject>,
    val startMs: Int,
    val window: Int,
)

@Serializable
data class BitmapCueManifest(
    val canvas: BitmapCanvas,
    val complete: Boolean,
    val cues: List<BitmapCue>,
    val forced: Boolean,
    val readyWindows: List<Int>,
    val windowCount: Int,
    val windowMs: Int,
)

// `off` and `len` name the picture's bytes in the pack of its cue's window.
@Serializable
data class BitmapObject(
    val height: Int,
    val len: Int,
    val off: Int,
    val width: Int,
    val x: Int,
    val y: Int,
)

@Serializable
data class CannotPlay(
    val picture: String? = null,
    val trackId: String?,
    val versionId: String,
)

@Serializable
data class Chapter(
    val name: String?,
    val picture: String? = null,
    val pictureState: String? = null,
    val startMs: Int,
)

@Serializable
data class Chosen(
    val asked: String,
    val because: String,
)

@Serializable
data class CollectionItemRequest(
    val titleId: String,
)

@Serializable
data class CollectionNameRequest(
    val name: String,
)

@Serializable
data class ContinueWatching(
    val entries: List<ContinueWatchingEntry>,
    val next: String?,
)

@Serializable
data class ContinueWatchingEntry(
    val episode: Episode? = null,
    val film: Film? = null,
    val lengthMs: Int?,
    val positionMs: Int,
    val show: Show? = null,
)

@Serializable
data class CurrentMatch(
    val cast: List<String>? = null,
    val creator: String? = null,
    val description: String? = null,
    val director: String? = null,
    val genres: List<String>? = null,
    val originalTitle: String? = null,
    val poster: String? = null,
    val providerId: String,
    val rating: Double? = null,
    val runtimeMs: Int? = null,
    val studio: String? = null,
    val title: String? = null,
    val year: Int? = null,
)

@Serializable
data class DeliveredPicture(
    val codec: String,
    val filmCodec: String? = null,
    val filmHeight: Int? = null,
    val filmWidth: Int? = null,
    val hdr: String,
    val height: Int,
    val rangePreservation: String? = null,
    val sent: String,
    val shown: String,
    val width: Int,
    val deliveredProfile: String? = null,
    val enhancementLayer: String? = null,
    val sourceProfile: String? = null,
    val transform: String? = null,
)

@Serializable
data class Device(
    val credential: String,
    val device: SignedInDevice? = null,
)

@Serializable
data class DeviceList(
    val devices: List<SignedInDevice>,
)

@Serializable
data class DeviceRequest(
    val code: String,
    val name: String? = null,
    val verifier: String,
)

@Serializable
data class DeviceStatementFile(
    val choosesAudio: Boolean? = null,
    val containers: List<String>? = null,
    val subtitles: List<String>? = null,
    // By container, in place of `subtitles`.
    val subtitlesByContainer: Map<String, List<String>>? = null,
)

@Serializable
data class DeviceStatementHl(
    val audio: List<AudioCapability>? = null,
    val separateAudio: Boolean? = null,
    val video: List<VideoCapability>? = null,
)

@Serializable
data class DeviceStatementSubtitles(
    val externalBitmap: List<String>? = null,
    val externalText: List<String>? = null,
)

@Serializable
data class DeviceSharedRequest(
    val shared: Boolean,
)

@Serializable
data class DeviceStatement(
    val audio: List<AudioCapability>? = null,
    val cannotPlay: List<CannotPlay>? = null,
    val delivery: List<String>? = null,
    val file: DeviceStatementFile? = null,
    val hls: DeviceStatementHl? = null,
    val subtitles: DeviceStatementSubtitles? = null,
    val video: List<VideoCapability>? = null,
    val failedTransformations: List<FailedTransformation>? = null,
)

@Serializable
data class DolbyVisionTransformation(
    val containers: List<String>,
    val enhancementLayers: List<String>? = null,
    val from: String,
    val to: String,
)

@Serializable
data class Episode(
    // TMDB's episode synopsis, omitted by the server when it has none.
    val description: String? = null,
    val id: String,
    val lastNumber: Int?,
    val lengthMs: Int? = null,
    val name: String?,
    val number: Int?,
    val pictureFormats: List<PictureFormat>? = null,
    val ready: Boolean,
    val seasonName: String?,
    val seasonNumber: Int,
    val seasonSpecials: Boolean,
    val showName: String,
    // The episode's still picture path, omitted by the server when it has none cached.
    val still: String? = null,
    val watched: Boolean? = null,
)

@Serializable
data class EpisodeDetails(
    // TMDB's facts, each omitted when the server has none. A fact of the wrong type or out of range decodes as none.
    val cast: List<String>? = null,
    val description: String? = null,
    val director: String? = null,
    val genres: List<String>? = null,
    val rating: Double? = null,
    val studio: String? = null,
    val id: String,
    val kind: String,
    val lastNumber: Int?,
    val lengthMs: Int? = null,
    val name: String?,
    val number: Int?,
    val positionMs: Int? = null,
    val ready: Boolean,
    val seasonId: String,
    val seasonName: String?,
    val seasonNumber: Int,
    val seasonSpecials: Boolean,
    val showId: String,
    val showName: String,
    // The episode's still picture path, omitted by the server when it has none cached.
    val still: String? = null,
    val versions: List<Version>,
    val watched: Boolean? = null,
)

@Serializable
data class FailedTransformation(
    val from: String,
    val reason: String? = null,
    val to: String,
    val versionId: String,
)

@Serializable
data class FileId(
    val clashes: Boolean,
    val imdbId: String? = null,
    val providerId: String? = null,
    val title: String? = null,
    val tmdbId: String? = null,
    val year: Int? = null,
)

@Serializable
data class Film(
    val id: String,
    val label: String?,
    val name: String,
    val pictureFormats: List<PictureFormat>? = null,
    val poster: String?,
    val watched: Boolean? = null,
    val widePicture: WidePicture?,
    val year: Int?,
)

@Serializable
data class FilmDetails(
    // TMDB's facts, each omitted when the server has none. A fact of the wrong type or out of range decodes as none.
    val cast: List<String>? = null,
    val description: String? = null,
    val director: String? = null,
    val genres: List<String>? = null,
    val rating: Double? = null,
    val studio: String? = null,
    val id: String,
    val kind: String,
    val label: String?,
    val lengthMs: Int? = null,
    val name: String,
    val positionMs: Int? = null,
    val poster: String?,
    val ready: Boolean,
    val versions: List<Version>,
    val watched: Boolean? = null,
    val widePicture: WidePicture?,
    val year: Int?,
)

@Serializable
data class FilmList(
    val films: List<Film>,
    val next: String?,
)

@Serializable
data class HowPicture(
    val codec: String,
    val filmCodec: String? = null,
    val filmHeight: Int? = null,
    val filmWidth: Int? = null,
    val hdr: String,
    val height: Int,
    val rangePreservation: String? = null,
    val sent: String,
    val shown: String,
    val width: Int,
    val deliveredProfile: String? = null,
    val enhancementLayer: String? = null,
    val sourceProfile: String? = null,
    val transform: String? = null,
)

@Serializable
data class HowSound(
    val channels: Int? = null,
    val codec: String? = null,
    val filmChannels: Int? = null,
    val filmCodec: String? = null,
    val sent: String,
)

@Serializable
data class How(
    val `as`: String,
    val picture: HowPicture,
    val sound: HowSound,
    val why: List<String>,
)

@Serializable
data class IdentityVersion(
    val minimums: Map<String, Map<String, Long>>? = null,
    val operations: List<String>,
    val optionalFields: Map<String, List<String>>? = null,
    val version: String,
)

@Serializable
data class Identity(
    val release: String,
    val service: String,
    val versions: List<IdentityVersion>,
)

@Serializable
data class LanguagePreferencesRequest(
    val audioMode: String,
    val preferredAudioLanguage: String? = null,
    val preferredSubtitleLanguage: String? = null,
    val subtitleMode: String,
)

@Serializable
data class LetterListLetter(
    val from: String,
    val letter: String,
)

@Serializable
data class LetterList(
    val letters: List<LetterListLetter>,
)

@Serializable
data class LanguagePreferences(
    val audioMode: String,
    val preferredAudioLanguage: String? = null,
    val preferredSubtitleLanguage: String? = null,
    val subtitleMode: String,
)

@Serializable
data class LibraryFilters(
    val audioLanguages: List<String>,
    val genres: List<String>,
    val subtitleLanguages: List<String>,
)

@Serializable
data class ManagementSession(
    val managementUntil: String? = null,
    val pinLockoutReset: Boolean,
)

@Serializable
data class ManagementSessionRequest(
    val proof: String,
)

@Serializable
data class MatchSuggestion(
    val cast: List<String>? = null,
    val creator: String? = null,
    val description: String? = null,
    val director: String? = null,
    val episodeCount: Int? = null,
    val id: String,
    val originalTitle: String? = null,
    val poster: String? = null,
    val runtimeMs: Int?,
    val seasonCount: Int? = null,
    val title: String,
    val year: Int?,
)

@Serializable
data class Me(
    val accountName: String? = null,
    val isOperator: Boolean,
)

@Serializable
data class PersonalCollection(
    val createdAt: String,
    val id: String,
    val items: List<SearchEntry>,
    val name: String,
    val updatedAt: String,
)

@Serializable
data class PersonalCollectionList(
    val collections: List<PersonalCollectionSummary>,
)

@Serializable
data class PersonalCollectionSummary(
    val createdAt: String,
    val id: String,
    val itemCount: Int,
    val name: String,
    val updatedAt: String,
)

@Serializable
data class Picture(
    val codec: String,
    val hdr: String,
    val height: Int,
    val width: Int,
)

@Serializable
data class PinRequest(
    val pin: String,
)

@Serializable
data class PlayabilityAnswer(
    val versions: List<PlayableVersion>,
)

@Serializable
data class PlayabilityRequest(
    val device: DeviceStatement,
)

// Playable, or not with the reason and action the contract names for it.
@Serializable
data class PlayableHere(
    val action: String? = null,
    val playable: Boolean,
    val reason: String? = null,
    val renditions: List<Rendition>? = null,
)

@Serializable
data class PlayableVersion(
    val id: String,
    val playableHere: PlayableHere,
)

@Serializable
data class MaxPicture(
    val width: Int,
    val height: Int,
)

@Serializable
data class PlayRequest(
    val audioTrackId: String? = null,
    val device: DeviceStatement,
    val maxBitrate: Long? = null,
    val maxPicture: MaxPicture? = null,
    val preferredAudioLanguage: String? = null,
    val preferredSubtitleLanguage: String? = null,
    val renditionId: String? = null,
    val showSigns: Boolean? = null,
    val startMs: Int? = null,
    val subtitleMode: String? = null,
    val subtitleTrackId: String? = null,
    val subtitlesOff: Boolean? = null,
    val titleId: String,
    val versionId: String? = null,
)

@Serializable
data class SubtitleWishes(
    val language: String? = null,
    val languageTrackId: String? = null,
    val signs: String? = null,
    val signsTrackId: String? = null,
)

// What Play did with the choice the profile keeps for the film or show: of each kind, whether the kept track was used.
@Serializable
data class KeptChoice(
    val audio: String? = null,
    val audioTrackId: String? = null,
    val subtitles: String? = null,
    val subtitleTrackId: String? = null,
)

@Serializable
data class Playback(
    val audio: List<TrackDelivery>,
    val chosen: Chosen?,
    val delivery: String,
    val endsAfterSilenceMs: Int,
    val fileStartMs: Int,
    val how: How,
    val id: String,
    val keptChoice: KeptChoice? = null,
    val lengthMs: Int,
    val link: String,
    val mimeType: String,
    val renditionId: String? = null,
    val reportEveryMs: Int,
    val selectedAudioTrackId: String? = null,
    val selectedSubtitleTrackId: String? = null,
    val startMs: Int,
    val streamStartMs: Int? = null,
    val subtitleWishes: SubtitleWishes? = null,
    val subtitles: List<TrackDelivery>,
    val titleId: String,
    val versionId: String,
)

@Serializable
data class PlaybackDelivery(
    val how: How,
    val revision: Int,
    val selectedAudioTrackId: String?,
    val versionId: String,
    val selectedSubtitleTrackId: String? = null,
    val subtitleWishes: SubtitleWishes? = null,
)

@Serializable
data class PlaybackReport(
    val hlsRenditionId: String? = null,
    val paused: Boolean? = null,
    val positionMs: Int,
)

@Serializable
data class Profile(
    val current: Boolean,
    val id: String,
    val name: String,
    val limited: Boolean? = null,
    val pinRequired: Boolean? = null,
    val protected: Boolean? = null,
)

@Serializable
data class ProfileLimitsRequest(
    val limited: Boolean,
)

@Serializable
data class ProfileList(
    val profiles: List<Profile>,
)

@Serializable
data class ProfileName(
    val name: String,
)

@Serializable
data class ProfileSelection(
    val profileId: String,
    val pin: String? = null,
)

@Serializable
data class ProtectionStatus(
    val householdGuard: String,
    val limited: Boolean,
    val lockedUntil: String? = null,
    val managementPeriodSeconds: Int,
    val managementUntil: String? = null,
    val maxPinDelaySeconds: Int,
    val pinEnabled: Boolean,
    val pinRequired: Boolean,
    val shared: Boolean,
    val sharedIdleSeconds: Int,
)

@Serializable
data class Refusal(
    val action: String,
    val playsWithout: List<String>? = null,
    val reason: String,
    val service: String,
)

@Serializable
data class RemovePinRequest(
    val proof: String? = null,
)

@Serializable
data class Rendition(
    val delivery: String,
    val id: String,
    val picture: DeliveredPicture,
)

@Serializable
data class ReorderCollectionRequest(
    val titleIds: List<String>,
)

// Exactly one of film and show.
@Serializable
data class SearchEntry(
    val film: Film? = null,
    val show: Show? = null,
)

@Serializable
data class SearchResults(
    val entries: List<SearchEntry>,
    val next: String?,
)

@Serializable
data class Season(
    val episodes: List<Episode>,
    val id: String,
    val name: String?,
    val number: Int,
    val specials: Boolean,
)

@Serializable
data class SeasonDetails(
    val episodes: List<Episode>,
    val id: String,
    val kind: String,
    val name: String?,
    val number: Int,
    val showId: String,
    val showName: String,
    val specials: Boolean,
)

@Serializable
data class Show(
    val id: String,
    val name: String,
    val poster: String?,
    val widePicture: WidePicture?,
    val year: Int?,
)

@Serializable
data class ShowContinueEpisode(
    val episode: Episode,
    val lengthMs: Int?,
    val positionMs: Int,
)

@Serializable
data class ShowDetails(
    // TMDB's facts, each omitted when the server has none. A fact of the wrong type or out of range decodes as none.
    val cast: List<String>? = null,
    val continueEpisode: ShowContinueEpisode? = null,
    val creator: String? = null,
    val description: String? = null,
    val genres: List<String>? = null,
    val id: String,
    val kind: String,
    val name: String,
    val poster: String?,
    val rating: Double? = null,
    val seasons: List<Season>,
    val studio: String? = null,
    val widePicture: WidePicture?,
    val year: Int?,
)

@Serializable
data class ShowList(
    val next: String?,
    val shows: List<Show>,
)

@Serializable
data class SignedInDevice(
    val app: String,
    val current: Boolean,
    val id: String,
    val lastUsedAt: String,
    val name: String?,
    val signedInAt: String,
    val pinRequired: Boolean? = null,
    val shared: Boolean? = null,
)

@Serializable
data class TitleMatch(
    val chosenByHand: Boolean,
    val currentMatch: CurrentMatch?,
    val fileCount: Int?,
    val fileId: FileId?,
    val fileName: String?,
    val folderName: String?,
    val kind: String,
    val matchVersion: String,
    val name: String,
    val providerName: String,
    val runtimeMs: Int?,
    val titleId: String,
    val year: Int?,
)

@Serializable
data class TitleMatchSuggestions(
    val kind: String,
    val providerName: String,
    val query: String,
    val suggestions: List<MatchSuggestion>,
    val titleId: String,
    val year: Int?,
)

@Serializable
data class TitleWatchedRequest(
    val watched: Boolean,
)

@Serializable
data class Track(
    val audioDescription: Boolean,
    val atmos: Boolean? = null,
    val beside: Boolean,
    val channels: Int?,
    val codec: String,
    val commentary: Boolean,
    val default: Boolean,
    val derivedFrom: String? = null,
    val forced: Boolean,
    val hearingImpaired: Boolean,
    val id: String,
    val image: Boolean,
    val kind: String,
    val language: String?,
    // Whether the server says this audio track is in the title's original language; null when unknown.
    val original: Boolean? = null,
    // ffprobe's own name for an audio track's profile, such as "DTS-HD MA"; null when it reported none.
    val profile: String? = null,
    val signsAndSongs: Boolean? = null,
    val text: Boolean,
    val title: String?,
)

@Serializable
data class TrackDelivery(
    val automaticSubtitleNeedsNewPlay: Boolean? = null,
    val automaticSubtitleTrackId: String? = null,
    val delivery: String,
    val fileOrder: Int?,
    val hlsRenditions: List<AudioHLSRendition>? = null,
    val link: String? = null,
    val reason: String?,
    val trackId: String,
)

@Serializable
data class TrackPicks(
    val audioTrackId: String?,
    val subtitleTrackId: String?,
    val subtitlesOff: Boolean,
)

@Serializable
data class TrackPicksRequest(
    val audioTrackId: String? = null,
    val subtitleTrackId: String? = null,
    val subtitlesOff: Boolean? = null,
)

@Serializable
data class TvApproval(
    val app: String,
    val code: String,
    val expiresAt: String,
    val name: String?,
)

@Serializable
data class TvApprovalRequest(
    val proof: String? = null,
    val pin: String? = null,
    val profileId: String? = null,
)

@Serializable
data class TvSignIn(
    val approveAt: String,
    val code: String,
    val expiresAt: String,
    val pollAfter: Int,
)

@Serializable
data class TvSignInFinish(
    val code: String,
    val verifier: String,
)

@Serializable
data class TvSignInRequest(
    val app: String,
    val challenge: String,
    val name: String? = null,
)

@Serializable
data class TvSignInWaiting(
    val expiresAt: String,
    val pollAfter: Int,
)

@Serializable
data class Version(
    val chapters: List<Chapter>?,
    val id: String,
    val lengthMs: Int?,
    val picture: Picture?,
    val reason: String? = null,
    val state: String,
    val tracks: List<Track>?,
)

@Serializable
data class VideoCapability(
    val codec: String,
    val dolbyVisionProfiles: List<Int>? = null,
    val interlaced: Boolean,
    val maxFrameRate: Double,
    val maxHeight: Int,
    val maxLevel: Int,
    val maxWidth: Int,
    val profiles: List<String>,
    val ranges: List<String>,
    val dolbyVisionTransformations: List<DolbyVisionTransformation>? = null,
)

@Serializable
data class WebDevice(
    val device: SignedInDevice,
)

@Serializable
data class WebSignInRequest(
    val code: String,
    val name: String? = null,
    val pageKey: String,
)

@Serializable
data class WidePicture(
    val height: Int,
    val lettering: Boolean,
    val link: String,
    val width: Int,
)

@Serializable
data class PictureFormat(
    val hdr: String,
    val size: String,
    val withoutDolbyVision: String? = null,
)

@Serializable
data class ProfileApprovalEntry(
    val decidedAt: String,
    val decision: String,
    val kind: String,
    val label: String?,
    val name: String,
    val poster: String?,
    val seasonNumber: Int? = null,
    val showId: String? = null,
    val showName: String? = null,
    val specials: Boolean? = null,
    val titleId: String,
    val widePicture: WidePicture?,
    val year: Int?,
)

@Serializable
data class ProfileApprovalList(
    val approvals: List<ProfileApprovalEntry>,
    val next: String?,
)

@Serializable
data class RevokeProfileApprovalsRequest(
    val titleIds: List<String>,
)

@Serializable
data class RevokeProfileApprovalsResult(
    val removed: Int,
)

@Serializable
data class SetProfileApprovalsRequest(
    val decision: String,
    val titleIds: List<String>,
)

@Serializable
data class SetProfileApprovalsResult(
    val decision: String,
    val updated: Int,
)

@Serializable
data class UnconvertedPictures(
    val id: String,
    val pictureFormats: List<PictureFormat>,
)

@Serializable
data class UnconvertedPicturesAnswer(
    val titles: List<UnconvertedPictures>,
)

@Serializable
data class UnconvertedPicturesRequest(
    val device: DeviceStatement,
    val preferredAudioLanguage: String? = null,
    val preferredSubtitleLanguage: String? = null,
    val titleIds: List<String>,
)

@Serializable
data class UnreviewedTitleEntry(
    val kind: String,
    val label: String?,
    val name: String,
    val poster: String?,
    val reason: String,
    val seasonNumber: Int? = null,
    val showId: String? = null,
    val showName: String? = null,
    val specials: Boolean? = null,
    val titleId: String,
    val unreviewedVersionCount: Int? = null,
    val widePicture: WidePicture?,
    val year: Int?,
)

@Serializable
data class UnreviewedTitleList(
    val entries: List<UnreviewedTitleEntry>,
    val next: String?,
)

const val service = "jellyscale"
enum class Action(val wire: String) {
    ASK_OPERATOR("ask-operator"),
    CHECK_ADDRESS("check-address"),
    CHOOSE_ANOTHER("choose-another"),
    ENTER_PIN("enter-pin"),
    PLAY_AGAIN("play-again"),
    RELOAD("reload"),
    RELOAD_PLAYLIST("reload-playlist"),
    RETRY("retry"),
    SIGN_IN("sign-in"),
    SIGN_IN_AGAIN("sign-in-again"),
    SWITCH_PROFILE("switch-profile"),
    UPDATE_APP("update-app"),
}
