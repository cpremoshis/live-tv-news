package com.livenews.core.data

/** One block of the channel guide: Favorites, a region, or Business. */
data class GuideSection(val id: String, val title: String, val channels: List<Channel>)

const val FAVORITES_SECTION_ID = "favorites"

/**
 * The guide's sections: Favorites first (if any), then each category in the lineup's order,
 * then any channels whose category the lineup doesn't list.
 */
fun buildSections(lineup: ChannelLineup, favorites: Set<String>): List<GuideSection> {
    val sections = mutableListOf<GuideSection>()
    val favs = lineup.channels.filter { it.id in favorites }
    if (favs.isNotEmpty()) sections += GuideSection(FAVORITES_SECTION_ID, "Favorites", favs)
    val known = lineup.categories.map { it.id }.toSet()
    lineup.categories.forEach { cat ->
        val chans = lineup.channels.filter { it.category == cat.id }
        if (chans.isNotEmpty()) sections += GuideSection(cat.id, cat.name, chans)
    }
    val other = lineup.channels.filter { it.category !in known }
    if (other.isNotEmpty()) sections += GuideSection("other", "Other", other)
    return sections
}

/** Where the channel is from: its country, or [categoryName] if no country is set. */
fun Channel.placeLabel(categoryName: String): String = country ?: categoryName

/** One-line label: where the channel is from, plus its language. */
fun Channel.locationLabel(categoryName: String): String {
    val place = placeLabel(categoryName)
    return if (language != null) "$place  ·  $language" else place
}
