package ai.opencode.server

import kotlin.random.Random

private val ADJECTIVES = listOf(
    "Amber", "Aurora", "Azure", "Breezy", "Bright", "Calm", "Cedar", "Clever", "Cloudy", "Copper",
    "Coral", "Crisp", "Crystal", "Dapper", "Dawn", "Dewy", "Dusky", "Eager", "Ember", "Fancy",
    "Fleet", "Fluffy", "Frosty", "Gentle", "Gilded", "Golden", "Hazel", "Honey", "Icy", "Indigo",
    "Ivory", "Jade", "Jolly", "Keen", "Lively", "Lucky", "Lunar", "Maple", "Mellow", "Misty",
    "Nimble", "Noble", "Olive", "Opal", "Pebble", "Peppy", "Plush", "Quiet", "Rapid", "Rosy",
    "Ruby", "Rustic", "Saffron", "Sandy", "Scarlet", "Serene", "Silky", "Silver", "Sleepy", "Snappy",
    "Solar", "Sonic", "Spry", "Starry", "Steady", "Sunny", "Swift", "Tidy", "Velvet", "Vivid",
    "Warm", "Whimsy", "Witty", "Zesty",
)

private val NOUNS = listOf(
    "Acorn", "Albatross", "Badger", "Beacon", "Bison", "Breeze", "Brook", "Canyon", "Comet", "Crane",
    "Dolphin", "Dragon", "Ember", "Falcon", "Fern", "Finch", "Fox", "Gecko", "Glacier", "Harbor",
    "Heron", "Hill", "Horizon", "Island", "Jay", "Kestrel", "Kite", "Koala", "Lagoon", "Lark",
    "Leaf", "Lynx", "Maple", "Meadow", "Meteor", "Moose", "Nebula", "Otter", "Owl", "Panda",
    "Pebble", "Pelican", "Pine", "Pony", "Puffin", "Quail", "Quartz", "Rabbit", "Raven", "Reef",
    "River", "Robin", "Sparrow", "Spruce", "Star", "Stone", "Storm", "Summit", "Swan", "Thistle",
    "Tiger", "Trail", "Valley", "Wave", "Willow", "Wren",
)

/** A friendly CamelCase name for a paired server that didn't carry one. */
fun randomServerName(among: List<OpenCodeServer> = emptyList(), random: Random = Random.Default): String {
    val taken = among.flatMap { server ->
        listOfNotNull(server.name?.trim()?.takeIf { it.isNotEmpty() }, server.displayName)
    }.map { it.lowercase() }.toSet()
    repeat(32) {
        val name = ADJECTIVES[random.nextInt(ADJECTIVES.size)] + NOUNS[random.nextInt(NOUNS.size)]
        if (name.lowercase() !in taken) return name
    }
    var suffix = 2
    while (true) {
        val name = ADJECTIVES[random.nextInt(ADJECTIVES.size)] + NOUNS[random.nextInt(NOUNS.size)] + suffix
        if (name.lowercase() !in taken) return name
        suffix += 1
    }
}
