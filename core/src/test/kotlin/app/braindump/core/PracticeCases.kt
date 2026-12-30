package app.braindump.core

private fun case(group: String, saved: List<String>, dump: String, vararg expect: String) =
    AiCase(dump, group, saved, listOf(dump), expect.toList())

private fun saved(vararg items: String) = items.toList()

/** The tests used for improving the AI, including [MUST_PASS]. Days: Thu 1, Fri 2, Sat 3, Sun 4, Mon 5, Tue 6. */
val PRACTICE = MUST_PASS + listOf(
    // Moving and changing
    case("moving", saved("R|Swimming lesson|2|16:00", "T|Buy goggles|-|-"), "swimming got moved to saturday", "1>R|Swimming lesson|3|16:00", "2="),
    case("moving", saved("R|Haircut|1|11:30?", "R|Football practice|1|18:00"), "cant do haircut tomorrow its now monday instead", "1>R|Haircut|5|11:30?", "2="),
    case("changing", saved("R|Piano lesson|2|17:00", "R|Nans birthday|7|-"), "piano is at 4 now not 5", "1>R|Piano lesson|2|16:00", "2="),
    case("moving", saved("R|Meet Josh at the park|3|14:00"), "josh cant do saturday so were meeting sunday at 1 instead", "1>R|Meet Josh at the park|4|13:00"),
    case("moving", saved("R|Vet for Biscuit|1|9:15?", "T|Buy cat food|-|-"), "vet appointmnt moved too friday", "1>R|Vet for Biscuit|2|9:15?", "2="),
    case("moving", saved("R|Drama club|0|15:30"), "drama clubs cancelled today doing it tmrw same time", "1>R|Drama club|1|15:30"),
    case("changing", saved("T|Buy apple juice|-|-"), "not apple juice get orange juice instead", "1>T|Buy orange juice ~ Get orange juice|-|-"),
    // Cancelling
    case("cancelling", saved("R|Bowling with Ella|3|-", "R|Dinner at Grandmas|4|-"), "bowling with ella isnt happening anymore", "2="),
    case("cancelling", saved("T|Return library books|-|-", "T|Buy poster paint|-|-"), "dont need poster paint anymore", "1="),
    case("cancelling", saved("R|Guitar lesson|1|17:30", "R|Guitar exam|9|-"), "guitar lesson cancelled", "2="),
    case("cancelling", saved("I|Start a podcast about bugs|-|-", "T|Tidy desk|-|-"), "scrap the podcast idea", "2="),
    // Adding a time to something saved
    case("adding a time", saved("T|Call Grandad|-|-", "T|Post the letter|-|-"), "call grandad at 7 tonight", "1>R|Call Grandad|0|19:00", "2="),
    case("adding a time", saved("T|Finish science poster|-|-", "T|Wash school jumper|-|-"), "science poster is due friday", "1>R|Finish science poster|2|-", "2="),
    case("adding a time", saved("R|School trip|6|-"), "school trip we have to be there for 7:45am", "1>R|School trip|6|07:45"),
    case("adding a time", saved("T|Take the recycling out|-|-"), "recycling tonight", "1>R|Take the recycling out|0|night"),
    // Vague follow-ups
    case("vague", saved("T|Buy milk|-|-", "R|Dinner with Tom|0|18:30"), "actually make it 7", "1=", "2>R|Dinner with Tom|0|19:00"),
    case("vague", saved("R|Cinema with Priya|2|19:00"), "no wait saturday", "1>R|Cinema with Priya|3|19:00"),
    case("vague", saved("R|Study group|1|16:00"), "its half 4 now", "1>R|Study group|1|16:30"),
    // Similar items that must not be mixed up
    case("similar items", saved("R|Dentist for Mia|1|10:00", "R|Dentist for Leo|2|15:00"), "leos dentist is now monday", "1=", "2>R|Dentist for Leo|5|15:00"),
    case("similar items", saved("T|Maths homework|-|-", "T|English homework|-|-"), "english homework is due thursday", "1=", "2>R|English homework|1|-"),
    case("similar items", saved("R|Dentist for Mia|1|10:00", "R|Dentist for Leo|2|15:00"), "the dentist moved to monday", "1=", "2=", "R|The dentist moved to monday ~ Dentist|5|-"),
    case("similar items", saved("T|Buy bread|-|-", "T|Buy bread flour|-|-"), "buy bread at 5pm", "1>R|Buy bread|-|17:00", "2="),
    // Several things at once
    case("several at once", saved(), "wash football kit, ring the bike shop about my brakes and bring 3 quid for cake sale on friday", "T|Wash football kit|-|-", "T|Ring the bike shop about my brakes|-|-", "R|Bring 3 quid for cake sale|2|-"),
    case("new and update", saved("R|Haircut|1|16:00"), "haircut is friday now also need to buy hair gel", "1>R|Haircut|2|16:00", "T|Buy hair gel|-|-"),
    case("new and update", saved("R|Band practice|0|17:00", "T|Learn bass line|-|-"), "band practice cancelled, text maya the new song list", "2=", "T|Text Maya the new song list|-|-"),
    case("several at once", saved(), "tidy room then hoover stairs oh and mums birthday is on the 20th", "T|Tidy room|-|-", "T|Hoover stairs|-|-", "R|Mums birthday|7|-"),
    case("several at once", saved("T|Buy batteries|-|-"), "plumber coming tuesday 8am, get lightbulbs", "1=", "R|Plumber coming ~ Plumber|6|08:00", "T|Get lightbulbs|-|-"),
    // Ideas
    case("ideas", saved(), "what if there was an app that tells you which bin goes out", "I|App that tells you which bin goes out ~ What if there was an app that tells you which bin goes out|-|-"),
    case("ideas", saved("T|Charge laptop|-|-"), "maybe build a marble run out of loo rolls", "1=", "I|Build a marble run out of loo rolls ~ Maybe build a marble run out of loo rolls|-|-"),
    case("ideas", saved(), "game idea where the floor is actually lava but only when music stops", "I|Game where the floor is lava but only when music stops ~ Game where the floor is actually lava but only when music stops ~ Game idea where the floor is lava but only when music stops ~ Game idea where the floor is actually lava but only when music stops|-|-"),
    // Duplicates
    case("duplicates", saved("T|Buy milk|-|-", "T|Email coach|-|-"), "buy milk", "1=", "2="),
    case("duplicates", saved("R|Swimming|1|17:00"), "swimming tmrw 5pm", "1="),
    case("duplicates", saved("T|Water the plants|-|-"), "water plants, sort out lego", "1=", "T|Sort out lego|-|-"),
    // Nothing saved matches
    case("no match", saved("R|Dentist|1|9:00?", "T|Buy milk|-|-"), "chess club friday 12:45", "1=", "2=", "R|Chess club|2|12:45?"),
    case("no match", saved("T|Fix bike|-|-"), "passport photo needed by monday", "1=", "R|Passport photo needed ~ Passport photo ~ Need passport photo|5|-"),
    // Used to be secret. They failed, were opened to find out why, and were replaced by new secret tests.
    case("new and update", saved("R|Boiler man|1|9:00?"), "boiler man coming friday now and need to move the car", "1>R|Boiler man ~ Boiler man coming|2|9:00?", "T|Move the car|-|-"),
    case("changing", saved("T|Buy eggs|-|-"), "make that 12 eggs", "1>T|Buy 12 eggs|-|-"),
)
