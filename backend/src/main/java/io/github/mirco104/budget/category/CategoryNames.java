package io.github.mirco104.budget.category;

import java.util.regex.Pattern;

/** Decision 142: a category name has no blanks at its ends, so the same name is always the same text. */
final class CategoryNames {

    // Every Unicode blank; String.strip() leaves out the non-breaking space
    private static final Pattern BLANKS_AT_THE_ENDS =
            Pattern.compile("^\\s+|\\s+$", Pattern.UNICODE_CHARACTER_CLASS);

    private CategoryNames() {
    }

    static String strip(String name) {
        return name == null ? null : BLANKS_AT_THE_ENDS.matcher(name).replaceAll("");
    }
}
