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
    case("similar items", saved("R|Piano exam|3|-", "R|Piano exam for Zoe|6|-"), "zoes piano exam is at 3:30pm", "1=", "2>R|Piano exam for Zoe|6|15:30"),
    case("adding a time", saved("T|Fix puncture|-|-", "T|Buy puncture kit|-|-"), "got to fix puncture by sunday", "1>R|Fix puncture|4|-", "2="),
    case("changing", saved("T|Invite 6 people to laser tag|-|-"), "laser tag is 8 people now", "1>T|Invite 8 people to laser tag|-|-"),
    case("new and update", saved("R|Movie night|2|20:00"), "movie nights cancelled. need to give zara her charger back", "T|Give Zara her charger back|-|-"),
    case("changing", saved("R|Bus to town|3|9:50?"), "bus is 10:05 not 9:50", "1>R|Bus to town|3|10:05?"),
    case("ideas", saved(), "idea: glow in the dark chalk. also buy chalk", "I|Glow in the dark chalk|-|-", "T|Buy chalk|-|-"),
    case("similar items", saved("R|Tennis with Ravi|1|16:00", "R|Tennis with Sam|3|16:00"), "tennis with sam is gonna be sunday instead", "1=", "2>R|Tennis with Sam|4|16:00"),
    case("moved", saved("R|Haircut|5|-", "T|Hoover the car|-|-"), "haircut isnt on monday, its 2 weeks from now at 5pm", "1>R|Haircut|14|17:00", "2="),
    case("moved", saved(), "cake sale a week from friday at 10am. bring tins tomorrow", "R|Cake sale|9|10:00", "R|Bring tins|1|-"),
    case("start and end", saved("T|Water the ferns|-|-"), "chess club thursday between 4 and half 5pm", "1=", "R|Chess club|1|16:00-17:30"),
    case("start and end", saved("R|Band practice|4|15:00-17:00"), "band practice goes on til 6pm. get new strings", "1>R|Band practice|4|15:00-18:00", "T|Get new strings|-|-"),
    // Added for one sentence about two things, before writing it.
    case("two things", saved(), "make a banner today for sports day on friday", "R|Make a banner|0|-", "R|Sports day|2|-"),
    case("two things", saved("R|Swimming|4|-"), "write the intro tomorrow for my history report in 2 weeks", "1=", "R|Write the intro|1|-", "R|History report due|14|-"),
    case("two things", saved(), "learn my lines tonight because the play is on saturday", "R|Learn my lines|0|night", "R|Play|3|-"),
    // Added for version 1.2, before writing any of it.
    case("repeats", saved(), "put the bins out every wednesday night", "R|Put the bins out|0*wed|night"),
    case("repeats", saved(), "clean out the hamster every week", "R|Clean out the hamster|-*week|-"),
    case("repeats", saved("R|Weekend away|10|-"), "mum and dads anniversary is 9th june every year", "1=", "R|Mum and dads anniversary|147*year|-"),
    case("two days", saved(), "football on saturday and sunday at 10am", "R|Football|3|10:00", "R|Football|4|10:00"),
    case("repeats", saved("R|Chess club|2*fri|15:30", "T|Oil the chess clock|-|-"), "chess club cancelled", "2="),
    case("two days", saved(), "text gran tonight but the parcel comes tomorrow at 9am", "R|Text gran|0|night", "R|Parcel comes ~ Parcel|1|09:00"),
    lists(saved("R|Swimming gala|3|-", "R|Football match|4|-", "T|Buy cereal|-|-"), null, "Swimming gala + Football match ; Buy cereal"),
    lists(saved("T|Water the tomatoes|-|-|Garden", "T|Email Mr Shah|-|-|School"), "plant the sunflower seeds", "Plant the sunflower seeds>Garden", "T|Plant the sunflower seeds|-|-"),
    lists(saved("T|Spelling test words|-|-", "T|Biology diagram|-|-", "T|Rake the leaves|-|-"), null, "Spelling test words + Biology diagram ; Rake the leaves"),
    lists(saved("T|Pay Mia back|-|-|Money", "T|Walk the dog|-|-|Pets"), "clean the hamster cage", "Clean the hamster cage>Pets", "T|Clean the hamster cage|-|-"),
    lists(saved("T|Mop the floor|-|-|Chores"), "what if i wrote a song about rain", "Mop the floor ; song about rain", "I|What if i wrote a song about rain ~ Write a song about rain ~ Song about rain|-|-"),
    lists(saved("R|Eye test|2|-|Health", "T|Buy pears|-|-|Shopping"), "blood test on monday 9am", "Blood test>Health", "R|Blood test|5|09:00"),
    lists(saved("R|Sleepover at Zaras|3|-|School", "T|Spelling test|-|-|School"), "zaras sleepover isnt school", "Sleepover at Zaras!School").copy(group = "changing lists"),
    lists(saved("T|Fix the shed door|-|-|Pets", "T|Brush the pony|-|-|Pets"), "the shed door isnt pets and get nails", "Fix the shed door!Pets", "T|Get nails|-|-").copy(group = "changing lists"),
    lists(saved("T|Learn the drums|-|-|House jobs", "R|Choir|2|16:00|Music"), "drums should go in the music list", "Learn the drums>Music").copy(group = "changing lists"),
)

private fun lists(saved: List<String>, dump: String?, lists: String, vararg expect: String) =
    AiCase(dump ?: saved.joinToString { it.split("|")[1] }, "lists", saved, listOfNotNull(dump), saved.indices.map { "${it + 1}=" } + expect, lists)
