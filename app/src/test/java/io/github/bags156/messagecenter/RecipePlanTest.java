package io.github.bags156.messagecenter;

import org.junit.Test;
import static org.junit.Assert.*;

public class RecipePlanTest {
    private static final String COCKTAIL = "\u201cBloody Basil\u201d\n- 2 basil leaves & 1 small blood orange peel > muddled\n- 1.5oz Blood Orange Juice\n- 2oz gin\n- 0.5 oz simple syrup\nShake and strain over ice";
    @Test public void writtenRecipesAreFound() {
        assertTrue(RecipePlan.written(COCKTAIL));
        assertTrue(RecipePlan.written("10.24.22 - " + COCKTAIL));
        assertTrue(RecipePlan.written("Pancakes\n1 1/2 cups flour\n2 tbsp sugar\n1 cup milk\n2 eggs\nWhisk and fry"));
        assertTrue(RecipePlan.written("2oz bourbon, 1oz lemon, 3/4 oz honey syrup, shake hard"));
        assertTrue(RecipePlan.written("Chili\n2 lbs ground beef\nOnion, peppers\n1 can beans\nSimmer an hour"));
    }
    @Test public void everydayMessagesAreNot() {
        assertFalse(RecipePlan.written("I need like 3 cups of coffee today lol"));
        assertFalse(RecipePlan.written("We did 2 shots and split a pizza, then 3 cans of beer each"));
        assertFalse(RecipePlan.written("Running 5 minutes late\nsorry\nsee you soon"));
        assertFalse(RecipePlan.written("Blood orange peel should be like 2-3 inches"));
        assertFalse(RecipePlan.written("Got the 5G plan\nit's fast\nreally fast"));
        assertFalse(RecipePlan.written(""));
    }
    @Test public void recipeLinksAreFound() {
        assertTrue(RecipePlan.link("https://www.allrecipes.com/recipe/21014/good-old-fashioned-pancakes/"));
        assertTrue(RecipePlan.link("https://cooking.nytimes.com/recipes/1017518-panzanella"));
        assertTrue(RecipePlan.link("https://someblog.com/recipes/best-chili"));
        assertTrue(RecipePlan.link("https://someblog.com/2024/05/easy-lasagna-recipe/"));
        assertFalse(RecipePlan.link("https://open.spotify.com/track/abc"));
        assertFalse(RecipePlan.link("https://example.com/precipe-maps"));
        assertTrue(RecipePlan.recipe("try this https://www.seriouseats.com/the-best-chili"));
    }
    @Test public void titlesComeFromTheFirstLine() {
        assertEquals("Bloody Basil", RecipePlan.title(COCKTAIL));
        assertEquals("Bloody Basil", RecipePlan.title("10.24.22 - " + COCKTAIL));
        assertEquals("Pancakes", RecipePlan.title("Pancakes\n1 1/2 cups flour"));
        assertEquals("", RecipePlan.title("2oz bourbon, 1oz lemon, shake"));
        assertEquals("", RecipePlan.title("Here's that drink I was telling you about last week.\n2oz gin"));
    }
    @Test public void linkNamesComeFromTheAddress() {
        assertEquals("Good old fashioned pancakes", RecipePlan.slugTitle("https://www.allrecipes.com/recipe/21014/good-old-fashioned-pancakes/"));
        assertEquals("Panzanella", RecipePlan.slugTitle("https://cooking.nytimes.com/recipes/1017518-panzanella"));
        assertEquals("Easy lasagna recipe", RecipePlan.slugTitle("https://someblog.com/2024/05/easy-lasagna-recipe.html"));
        assertEquals("", RecipePlan.slugTitle("https://example.com/recipes/123"));
    }
    @Test public void theSameRecipeSentAgainMatches() {
        assertEquals(RecipePlan.sameKey(COCKTAIL), RecipePlan.sameKey("10.24.22 - " + COCKTAIL));
        assertNotEquals(RecipePlan.sameKey(COCKTAIL), RecipePlan.sameKey("Pancakes\n1 cup flour"));
    }
}
