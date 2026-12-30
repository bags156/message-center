package io.github.bags156.messagecenter;

import org.junit.Test;
import static org.junit.Assert.*;

public class QualityPlanTest {
    @Test public void longMultilineMessagesKeepEveryCharacterAndSurrogatePair() {
        String source="Hello 🙂. ".repeat(230)+"\n\nSecond paragraph, https://example.com.\n";
        StringBuilder joined=new StringBuilder();
        for(String part:QualityPlan.fragments(source)){assertTrue(part.length()<=800);assertFalse(Character.isHighSurrogate(part.charAt(part.length()-1)));joined.append(part);}
        assertEquals(source,joined.toString());
    }
    @Test public void casualSpanishGetsOneGenderFormAndClosedMarks() {
        assertEquals("¡Suena bien! 👍",QualityPlan.tidy("¡Suena bien 👍","es"));
        assertEquals("¿Viste? ¡Estoy muerto de la risa! 💀",QualityPlan.tidy("¿Viste? ¡Estoy muerto de la risa 💀","es"));
        assertEquals("¡Qué bien!",QualityPlan.tidy("¡Qué bien.","es"));
        assertEquals("Tranquilo, ¡tómate tu tiempo!",QualityPlan.tidy("Tranquilo/a, ¡tómate tu tiempo!","es"));
        assertEquals("Estoy agotado, me voy a dormir.",QualityPlan.tidy("Estoy agotad@, me voy a dormir.","es"));
        assertEquals("Los niños",QualityPlan.tidy("Los/as niños/as","es"));
        // Left alone: emails, already-closed or nested marks, and other languages.
        assertEquals("Escríbeme a ana@example.com",QualityPlan.tidy("Escríbeme a ana@example.com","es"));
        assertEquals("¡Hola, ¿cómo estás?",QualityPlan.tidy("¡Hola, ¿cómo estás?","es"));
        assertEquals("Te quiero, ¡nos vemos pronto! ❤️",QualityPlan.tidy("Te quiero, ¡nos vemos pronto! ❤️","es"));
        assertEquals("tired/a",QualityPlan.tidy("tired/a","en"));
    }
    @Test public void textingPromptDependsOnlyOnTheLanguages() {
        String casual=QualityPlan.prefix("en","es",true);
        assertTrue(casual.contains("casual text message")&&casual.contains("tú")&&casual.contains("Keep every emoji"));
        assertEquals(casual,QualityPlan.prefix("en","es",true));
        assertFalse(QualityPlan.prefix("en","es",false).contains("casual"));
        assertFalse(QualityPlan.prefix("es","en",true).contains("tú"));
        assertTrue(QualityPlan.prefix("es","en",true).contains("casual text message"));
        assertTrue(casual.startsWith("<start_of_turn>user\n")&&casual.endsWith(":\n\n\n"));
    }
    @Test public void changedNumbersArePutBack() {
        assertEquals("¿Un cohete en 20?",QualityPlan.keepNumbers("rocket in 20?","¿Un cohete en 2020?"));
        assertEquals("Llego en 15 minutos, somos 4",QualityPlan.keepNumbers("Be there in 15 minutes, there are 4 of us","Llego en 50 minutos, somos 4"));
        // Left alone: right already, another way of writing it, moved around, spelled out, or a time.
        assertEquals("Cuesta 3,5 dólares",QualityPlan.keepNumbers("It costs 3.5 dollars","Cuesta 3,5 dólares"));
        assertEquals("El 25/12",QualityPlan.keepNumbers("On 12/25","El 25/12"));
        assertEquals("Tengo dos",QualityPlan.keepNumbers("I have 2","Tengo dos"));
        assertEquals("Cena a las 19 h",QualityPlan.keepNumbers("Dinner at 7pm","Cena a las 19 h"));
        assertEquals("Nos vemos a las 19:00",QualityPlan.keepNumbers("See you at 7","Nos vemos a las 19:00"));
        assertEquals("¡Hola!",QualityPlan.keepNumbers("Hi!","¡Hola!"));
        assertEquals("Juego Win10 en 20",QualityPlan.keepNumbers("Playing Win10 in 20","Juego Win10 en 2020"));
    }
    @Test public void alteredLinksCodesTimesAndMissingEmojiAreRejected() {
        String source="Sam: 7:30 🙂 https://example.com/a?x=1&y=2 code 123456";
        assertTrue(QualityPlan.preserves(source,"Sam: 7:30 🙂 https://example.com/a?x=1&y=2 código 123456"));
        assertFalse(QualityPlan.preserves(source,"Sam: 7:30 🙂 https://example.com/b?x=1&y=2 código 123456"));
        assertFalse(QualityPlan.preserves(source,"Sam: 7:30 🙂 https://example.com/a?x=1&y=2 código 654321"));
        assertFalse(QualityPlan.preserves(source,"Sam: 8:30 🙂 https://example.com/a?x=1&y=2 código 123456"));
        assertFalse(QualityPlan.preserves(source,"Sam: 7:30 https://example.com/a?x=1&y=2 código 123456"));
    }
    @Test public void controlTokensAndBlankOutputsAreNotTranslations() {
        assertFalse(QualityPlan.preserves("Hello", " "));
        assertFalse(QualityPlan.preserves("Hello", "Hola<end_of_turn>"));
        assertFalse(QualityPlan.preserves("Contact sam@example.com", "Contacta a sam@other.com"));
        assertTrue(QualityPlan.preserves("Hello 🙂🙂", "Hola 🙂🙂"));
        assertFalse(QualityPlan.preserves("Hello 🙂🙂", "Hola 🙂"));
    }
    @Test public void joinedEmojiFlagsAndAddedReactionsKeepTheirIdentity() {
        assertTrue(QualityPlan.preserves("Hello 👩‍🚀 🇺🇸 1️⃣", "Hola 👩‍🚀 🇺🇸 1️⃣"));
        assertFalse(QualityPlan.preserves("Hello 👩‍🚀", "Hola 👩🚀"));
        assertFalse(QualityPlan.preserves("Hello 🇺🇸", "Hola 🇸🇺"));
        assertFalse(QualityPlan.preserves("Hello ❤️", "Hola ❤"));
        assertFalse(QualityPlan.preserves("Hello", "Hola ❤️"));
        assertFalse(QualityPlan.preserves("Hello 🙂", "Hola 🙂🙂"));
    }

    @org.junit.Test public void friendsAreAmigosNotUncles() {
        assertEquals("¡Qué bueno verte ayer, amigo! Te lo devolveré algún día.",QualityPlan.tidy("¡Qué bueno verte ayer, tío! Te lo devolveré algún día.","es","Good to see you yesterday, man! I'll give it back someday.",true));
        assertEquals("Amigo, ¿vienes?",QualityPlan.tidy("Tío, ¿vienes?","es","Dude, are you coming?",true));
        assertEquals("¡Hola, amiga!",QualityPlan.tidy("¡Hola, tía!","es","Hey girl!",true));
        // Really an uncle or aunt, or "tío" inside a sentence: left alone.
        assertEquals("¡Hola, tío!",QualityPlan.tidy("¡Hola, tío!","es","Hi uncle!",true));
        assertEquals("Saludos a tu tío.",QualityPlan.tidy("Saludos a tu tío.","es","Say hi to your uncle.",true));
        assertEquals("Vi a tu tío ayer, qué gracioso.",QualityPlan.tidy("Vi a tu tío ayer, qué gracioso.","es","Saw your uncle yesterday, so funny.",true));
        // Only when texting in Spanish.
        assertEquals("¡Qué bueno verte, tío!",QualityPlan.tidy("¡Qué bueno verte, tío!","es","Good to see you, man!",false));
    }
    @org.junit.Test public void latinAmericanWordsAndSpelling() {
        assertEquals("¡Qué genial! 🔥",QualityPlan.tidy("¡Qué guay! 🔥","es","That's sick! 🔥",true));
        assertEquals("¡Qué increíble! 🔥",QualityPlan.tidy("¡Qué pasada! 🔥","es","That's sick! 🔥",true));
        assertEquals("¡La rompiste esta noche!",QualityPlan.tidy("¡Lo petaste esta noche!","es","You killed it tonight",true));
        assertEquals("Es genial, de verdad.",QualityPlan.tidy("Es guay, de verdad.","es","It's cool, really.",true));
        // A misspelling the model makes often.
        assertEquals("¡Lo logré! Conseguí las últimas dos entradas.",QualityPlan.tidy("¡Lo logré! Consiguí las últimas dos entradas.","es"));
        // Words that only contain them are left alone.
        assertEquals("Guayaquil es lindo.",QualityPlan.tidy("Guayaquil es lindo.","es","Guayaquil is nice.",true));
    }
}
