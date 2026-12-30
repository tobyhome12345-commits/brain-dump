package app.braindump.core

private fun case(group: String, saved: List<String>, dump: String, vararg expect: String) =
    AiCase(dump, group, saved, listOf(dump), expect.toList())

private fun saved(vararg items: String) = items.toList()

/**
 * Locked away: written before any tuning, never used for tuning and never copied into the prompt.
 * The runner only prints their score. If one has to be opened to find a problem, replace it with a new one.
 */
val SECRET = listOf(
    case("moving", saved("R|Optician|0|14:00", "T|Clean glasses|-|-"), "opticians been pushed to friday", "1>R|Optician|2|14:00", "2="),
    case("changing", saved("R|Judo|1|18:30"), "judos at 6 tomorrow not half 6", "1>R|Judo|1|18:00"),
    case("cancelling", saved("R|Sleepover at Kais|2|-", "R|Kais birthday party|10|-"), "sleepover at kais is off", "2="),
    case("adding a time", saved("R|Parents evening|6|-"), "parents evening is at 5:20pm", "1>R|Parents evening|6|17:20"),
    case("vague", saved("T|Hoover the car|-|-", "R|Rugby match|3|10:00"), "actually its 11", "1=", "2>R|Rugby match|3|11:00"),
    case("moving", saved("R|Lunch with Auntie Jo|4|12:30?"), "auntie jo cant make sunday can we do saturday", "1>R|Lunch with Auntie Jo|3|12:30?"),
    case("similar items", saved("R|Maths test|1|-", "R|Science test|5|-"), "science test moved to tuesday", "1=", "2>R|Science test|6|-"),
    case("cancelling", saved("T|Order new trainers|-|-"), "dont bother ordering the trainers"),
    case("several at once", saved(), "defrost chicken, sign the trip form, pay back amir", "T|Defrost chicken|-|-", "T|Sign the trip form|-|-", "T|Pay back Amir|-|-"),
    case("new and update", saved("R|Eye test|2|10:30?", "T|Find old glasses|-|-"), "eye test is now thursday and i gotta print my ticket", "1>R|Eye test|1|10:30?", "2=", "T|Print my ticket|-|-"),
    case("ideas", saved(), "would be cool to make a board game about postmen", "I|Make a board game about postmen ~ Board game about postmen ~ Would be cool to make a board game about postmen|-|-"),
    case("duplicates", saved("T|Practise spellings|-|-"), "practise spellings", "1="),
    case("no match", saved("R|Coding club|1|15:45"), "taking the dog to the groomers on saturday at 10am", "1=", "R|Taking the dog to the groomers ~ Take the dog to the groomers|3|10:00"),
    case("similar items", saved("R|Flu jab|2|-", "R|Flu jab for Dad|5|-"), "dads flu jab is at 2:15pm", "1=", "2>R|Flu jab for Dad|5|14:15"),
    case("adding a time", saved("T|Fix puncture|-|-", "T|Buy puncture kit|-|-"), "got to fix puncture by sunday", "1>R|Fix puncture|4|-", "2="),
    case("changing", saved("T|Invite 6 people to laser tag|-|-"), "laser tag is 8 people now", "1>T|Invite 8 people to laser tag|-|-"),
    case("new and update", saved("R|Movie night|2|20:00"), "movie nights cancelled. need to give zara her charger back", "T|Give Zara her charger back|-|-"),
    case("changing", saved("R|Bus to town|3|9:50?"), "bus is 10:05 not 9:50", "1>R|Bus to town|3|10:05?"),
    case("ideas", saved(), "idea: glow in the dark chalk. also buy chalk", "I|Glow in the dark chalk|-|-", "T|Buy chalk|-|-"),
    case("similar items", saved("R|Tennis with Ravi|1|16:00", "R|Tennis with Sam|3|16:00"), "tennis with sam is gonna be sunday instead", "1=", "2>R|Tennis with Sam|4|16:00"),
)
