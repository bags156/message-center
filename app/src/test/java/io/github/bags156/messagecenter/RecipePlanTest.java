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
    private static final String MEXICORN="3 cans of Mexicorn\n1 can green chiles\n1 can jalapeno peppers\n16 oz sharp cheddar cheese\nFrito scoops";
    private static final String V60="My V60 recipe is 20g coffee 40g water 40s bloom swirled then slowly pour to 300g by 1:40 and swirl again.";
    @Test public void shoppingListsAreNotRecipes() {
        assertFalse(RecipePlan.written("yellow onion (2)\nmilk\nchicken broth (maybe 2)\nheavy cream (enough for 1 cup)\nhead of broccoli (2)\n2 bags of sharp cheddar cheese\n8 oz cream cheese\nbutter"));
        assertTrue(RecipePlan.written(MEXICORN));
        assertTrue(RecipePlan.written(V60));
    }
    @Test public void namesWithoutATitleLine() {
        assertArrayEquals(new String[]{"Mexicorn & green chiles","3 cans of Mexicorn\n1 can green chiles\n1 can jalapeno peppers\n16 oz sharp cheddar cheese\nFrito scoops"},RecipePlan.named(MEXICORN));
        assertEquals("My V60 recipe",RecipePlan.named(V60)[0]);
        assertTrue(RecipePlan.named(V60)[1].startsWith("20g coffee"));
        assertEquals("Bloody Basil",RecipePlan.named(COCKTAIL)[0]);
        assertFalse(RecipePlan.named(COCKTAIL)[1].contains("Bloody Basil"));
    }
    @Test public void aRecipeSentAgainALittleChangedIsTheSame() {
        String later=COCKTAIL.replace("- 0.5 oz simple syrup","- 0.75oz simple syrup (I used honey)");
        assertTrue(RecipePlan.same("10.24.22 - "+COCKTAIL,later));
        assertTrue(RecipePlan.same("https://www.halfbakedharvest.com/maple-glazed-doughnuts/","oh and https://www.halfbakedharvest.com/maple-glazed-doughnuts/"));
        assertFalse(RecipePlan.same(COCKTAIL,MEXICORN));
        assertFalse(RecipePlan.same(MEXICORN,"3 cans of corn\n2 cups flour\n1 tbsp salt\nBake 20 min"));
    }
    @Test public void aReactionQuotingARecipeIsNotOne() {
        assertFalse(RecipePlan.recipe("Liked \u201chttps://www.halfbakedharvest.com/sun-dried-tomato-\u2026\u201d"));
        assertFalse(RecipePlan.recipe("Loved \u201c" + COCKTAIL + "\u201d"));
        assertTrue(RecipePlan.recipe("https://www.halfbakedharvest.com/sun-dried-tomato-chicken/"));
    }
    @Test public void dishNamesComeFromTheRecipePage() {
        String yoast = "<html><head><script type=\"application/ld+json\">{\"@context\":\"https://schema.org\",\"@graph\":[{\"@type\":\"WebPage\",\"name\":\"Page\"},"
            + "{\"@type\":\"Recipe\",\"name\":\"Sun Dried Tomato Chicken &amp; Orzo\",\"author\":{\"@type\":\"Person\",\"name\":\"Tieghan\"}}]}</script></head></html>";
        assertEquals("Sun Dried Tomato Chicken & Orzo", RecipePlan.recipeName(yoast));
        assertEquals("Baked Feta Pasta", RecipePlan.recipeName("<script type='application/ld+json'>[{\"@type\":[\"Recipe\"],\"name\":\" Baked Feta Pasta \"}]</script>"));
        assertEquals("", RecipePlan.recipeName("<script type=\"application/ld+json\">{\"@type\":\"Article\",\"name\":\"Not food\"}</script>"));
        assertEquals("", RecipePlan.recipeName("<script type=\"application/ld+json\">{broken</script>"));
        assertEquals("Jalapeño Cheddar Cornbread Biscuits", RecipePlan.dish("Jalapeño Cheddar Cornbread Biscuits. - Half Baked Harvest"));
        assertEquals("Maple Glazed Doughnuts", RecipePlan.dish("Maple Glazed Doughnuts | Half Baked Harvest"));
        assertEquals("Panzanella", RecipePlan.dish("Panzanella"));
    }
    @Test public void theSameRecipeSentAgainMatches() {
        assertEquals(RecipePlan.sameKey(COCKTAIL), RecipePlan.sameKey("10.24.22 - " + COCKTAIL));
        assertNotEquals(RecipePlan.sameKey(COCKTAIL), RecipePlan.sameKey("Pancakes\n1 cup flour"));
    }
}
