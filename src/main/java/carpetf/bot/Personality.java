package carpetf.bot;

import java.util.concurrent.ThreadLocalRandom;

/** Independent combat preferences, each from zero to five. */
public record Personality(int aggression, int chill, int defense) {
    static Personality roll() {
        var random = ThreadLocalRandom.current();
        return new Personality(random.nextInt(6), random.nextInt(6), random.nextInt(6));
    }
}
