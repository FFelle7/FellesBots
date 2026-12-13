package carpetf.bot;

import net.minecraft.util.RandomSource;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Random player-like names: word pairs, numbers, clan-style tags, xX_..._Xx, leetspeak, years and first
 * names, in the styles real Minecraft usernames use. Well over a billion combinations, always 3-16 letters,
 * digits or underscores.
 */
final class BotNames {
    private static final Pattern VALID = Pattern.compile("[A-Za-z0-9_]{3,16}");
    private static final int ATTEMPTS = 50;

    private static final String[] ADJECTIVES = {
        "Silent", "Dark", "Swift", "Frozen", "Toxic", "Crimson", "Shadow", "Lucky", "Mad", "Wild", "Lazy", "Angry",
        "Happy", "Sneaky", "Golden", "Iron", "Diamond", "Hyper", "Ultra", "Mega", "Tiny", "Big", "Epic", "Cool",
        "Salty", "Spicy", "Crispy", "Sweaty", "Cracked", "Washed", "Based", "Cursed", "Blessed", "Rapid", "Night",
        "Storm", "Ghost", "Lunar", "Solar", "Neon", "Pixel", "Retro", "Frosty", "Blazing", "Mystic", "Royal", "Feral",
        "Rogue", "Savage", "Chill", "Fluffy", "Grumpy", "Sleepy", "Hungry", "Noisy", "Quiet", "Brave", "Clumsy",
        "Witty", "Rusty", "Shiny", "Venom", "Void", "Ender", "Nether", "Astral", "Cosmic", "Atomic", "Turbo", "Nitro",
        "Hidden", "Broken", "Lost", "Final", "Prime", "Alpha", "Omega", "Zero", "Infinite", "Electric", "Molten",
        "Icy", "Stormy", "Dusty", "Smoky", "Bloody", "Holy", "Unholy", "Silly", "Goofy", "Little", "Mighty", "Stealthy",
        "Wicked", "Fearless", "Reckless", "Vicious", "Evil", "Kind", "Pure", "Bitter", "Sour", "Sharp", "Heavy",
        "Quick", "Slow", "Proud", "Humble", "Odd", "Strange", "Ancient", "Modern", "Cyber", "Primal", "Arctic",
    };
    private static final String[] NOUNS = {
        "Wolf", "Fox", "Dragon", "Tiger", "Panda", "Shark", "Eagle", "Raven", "Viper", "Cobra", "Bear", "Lion", "Hawk",
        "Ninja", "Knight", "Wizard", "Hunter", "Sniper", "Reaper", "Ghost", "Demon", "Angel", "King", "Queen", "Lord",
        "Slayer", "Blade", "Sword", "Axe", "Mace", "Arrow", "Bow", "Shield", "Crystal", "Anchor", "Totem", "Pearl",
        "Creeper", "Zombie", "Skeleton", "Enderman", "Blaze", "Wither", "Golem", "Piglin", "Warden", "Phantom", "Slime",
        "Potato", "Cookie", "Taco", "Pickle", "Waffle", "Noodle", "Muffin", "Donut", "Bacon", "Nugget", "Toast",
        "Storm", "Thunder", "Flame", "Frost", "Shadow", "Spark", "Comet", "Star", "Moon", "Sun", "Nova", "Void", "Rift",
        "Gamer", "Player", "Legend", "Hero", "Villain", "Boss", "Chief", "Captain", "Pilot", "Rider", "Runner", "Clutch",
        "Combo", "Crit", "Strafe", "Tap", "Hit", "Rod", "Pot", "Gap", "Pvper", "Tryhard", "Sweat", "Noob", "Pro", "Bot",
        "Duck", "Goose", "Frog", "Cat", "Dog", "Bunny", "Otter", "Koala", "Sloth", "Moose", "Yeti", "Kraken", "Hydra",
        "Titan", "Giant", "Monk", "Samurai", "Viking", "Pirate", "Bandit", "Outlaw", "Ranger", "Archer", "Mage",
        "Byte", "Pixel", "Glitch", "Lag", "Ping", "Frame", "Block", "Cube", "Brick", "Stone", "Ore", "Ingot", "Emerald",
    };
    private static final String[] FIRST_NAMES = {
        "Jake", "Liam", "Noah", "Ethan", "Lucas", "Mason", "Leo", "Max", "Finn", "Oscar", "Felix", "Hugo", "Elias",
        "Ollie", "Jack", "Sam", "Alex", "Ben", "Theo", "Adam", "Emma", "Mia", "Lily", "Ella", "Zoe", "Nora", "Luna",
        "Ava", "Chloe", "Ruby", "Isla", "Freya", "Kai", "Ryan", "Dylan", "Tyler", "Josh", "Nate", "Luke", "Owen",
        "Erik", "Lars", "Nils", "Jonas", "Emil", "Axel", "Viktor", "Mateo", "Diego", "Marco", "Luca", "Pablo", "Ivan",
    };
    private static final String[] PREFIXES = {"Itz", "Its", "Im", "iAm", "Mr", "The", "Not", "Real", "Just", "OG", "Lil", "Big", "Sir", "Dr", "x"};
    private static final String[] SUFFIXES = {"PvP", "MC", "YT", "TTV", "HD", "God", "King", "Main", "Gaming", "Plays", "Pro", "Alt", "XD", "Official"};

    private BotNames() {
    }

    static String random(RandomSource random) {
        for (int i = 0; i < ATTEMPTS; i++) {
            String name = build(random);
            if (VALID.matcher(name).matches()) {
                return name;
            }
        }
        return pick(random, NOUNS) + random.nextInt(10_000);
    }

    private static String build(RandomSource random) {
        String adj = pick(random, ADJECTIVES);
        String noun = pick(random, NOUNS);
        return switch (random.nextInt(12)) {
            case 0 -> style(adj, noun, random);
            case 1 -> style(adj, noun, random) + number(random);
            case 2 -> lower(adj) + "_" + lower(noun);
            case 3 -> pick(random, PREFIXES) + noun + (random.nextBoolean() ? "" : number(random));
            case 4 -> "xX_" + noun + "_Xx";
            case 5 -> lower(noun) + year(random);
            case 6 -> noun + pick(random, SUFFIXES);
            case 7 -> leet(adj + noun, random);
            case 8 -> pick(random, FIRST_NAMES) + (random.nextBoolean() ? "_" : "") + number(random);
            case 9 -> stretch(noun, random) + (random.nextBoolean() ? "" : number(random));
            case 10 -> noun + "_" + pick(random, NOUNS) + (random.nextBoolean() ? "" : random.nextInt(100));
            default -> pick(random, PREFIXES) + adj + noun;
        };
    }

    /** The same two words written the ways people write them: ShadowWolf, shadowwolf, shadow_wolf, Shadowwolf, _ShadowWolf_. */
    private static String style(String first, String second, RandomSource random) {
        return switch (random.nextInt(6)) {
            case 0 -> lower(first + second);
            case 1 -> lower(first) + "_" + lower(second);
            case 2 -> first + lower(second);
            case 3 -> "_" + first + second + "_";
            case 4 -> first + "_" + second;
            default -> first + second;
        };
    }

    /** Short numbers are far more common than long ones, like real names. */
    private static String number(RandomSource random) {
        return switch (random.nextInt(4)) {
            case 0 -> Integer.toString(random.nextInt(10));
            case 1 -> Integer.toString(random.nextInt(100));
            case 2 -> Integer.toString(random.nextInt(1_000));
            default -> Integer.toString(random.nextInt(10_000));
        };
    }

    private static String year(RandomSource random) {
        return Integer.toString(2000 + random.nextInt(16));
    }

    /** Swaps some letters for look-alike digits: Shadow -> Sh4d0w. */
    private static String leet(String word, RandomSource random) {
        StringBuilder out = new StringBuilder(word.length());
        for (char c : word.toCharArray()) {
            char swapped = switch (Character.toLowerCase(c)) {
                case 'a' -> '4';
                case 'e' -> '3';
                case 'i' -> '1';
                case 'o' -> '0';
                case 's' -> '5';
                case 't' -> '7';
                default -> c;
            };
            out.append(random.nextInt(3) == 0 ? c : swapped);
        }
        return out.toString();
    }

    /** Repeats the last letter: Wolf -> Wolfff. */
    private static String stretch(String word, RandomSource random) {
        return word + String.valueOf(word.charAt(word.length() - 1)).repeat(1 + random.nextInt(3));
    }

    private static String lower(String word) {
        return word.toLowerCase(Locale.ROOT);
    }

    private static String pick(RandomSource random, String[] words) {
        return words[random.nextInt(words.length)];
    }
}
