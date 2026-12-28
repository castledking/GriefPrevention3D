package com.griefprevention.legacy;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

class LegacyScrollCommandTest
{
    @Test void parsingConsumesOnlyTheCommandAndLeavesArgumentsToTheAdapter()
    {
        for (String label : Arrays.asList("sr", "src", "scrollresize", "scrollresizeclaim"))
        {
            assertEquals(1, LegacyScroll.commandLength(new String[]{label}));
            assertEquals(1, LegacyScroll.commandLength(new String[]{"/" + label.toUpperCase(Locale.ROOT), "cancel"}));
        }
        assertEquals(2, LegacyScroll.commandLength(new String[]{"/CLAIM", "Sr", "cancel"}));
        assertEquals(2, LegacyScroll.commandLength(new String[]{"claim", "ScrollResize"}));
        for (String unrelated : Arrays.asList("", "claim", "srx", "scroll", "//sr", "claim src",
                "claim scrollresizeclaim", "claim mode sr", "aclaim sr"))
            assertEquals(0, LegacyScroll.commandLength(unrelated.split(" ")), unrelated);
    }

    @Test void suggestionsPreserveOtherCommandsAndOnlyOfferCancelAfterRecognizedForms()
    {
        List<String> base = Arrays.asList("sethome", "sr");
        assertEquals(Arrays.asList("sethome", "sr", "scrollresize", "src", "scrollresizeclaim"),
                LegacyScroll.suggest(new String[]{"S"}, base));
        assertEquals(Arrays.asList("sethome", "sr"), base);
        List<String> none = Collections.emptyList();
        assertEquals(Arrays.asList("sr", "scrollresize"), LegacyScroll.suggest(new String[]{"CLAIM", "s"}, none));
        for (String input : Arrays.asList("sr ", "SRC ca", "scrollresize C", "scrollresizeclaim can",
                "claim Sr c", "Claim scrollresize CA"))
            assertEquals(Collections.singletonList("cancel"), LegacyScroll.suggest(input.split(" ", -1), none), input);
        for (String unrelated : Arrays.asList("claim src ", "claim sr use", "sr cancel ", "aclaim sr ", "sc "))
            assertEquals(none, LegacyScroll.suggest(unrelated.split(" ", -1), none), unrelated);
    }
}
