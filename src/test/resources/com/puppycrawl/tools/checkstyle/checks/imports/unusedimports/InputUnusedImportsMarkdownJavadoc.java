/*
UnusedImports
processJavadoc = (default)true
violateExecutionOnNonTightHtml = (default)false


*/
package com.puppycrawl.tools.checkstyle.checks.imports.unusedimports;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale; // violation 'Unused import - java.util.Locale.'
import java.util.Map;
import java.util.Properties; // violation 'Unused import - java.util.Properties.'
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean; // violation 'Unused import - java.util.concurrent.atomic.AtomicBoolean.'
import java.util.concurrent.atomic.AtomicInteger; // violation 'Unused import - java.util.concurrent.atomic.AtomicInteger.'
import java.util.concurrent.atomic.AtomicLong; // violation 'Unused import - java.util.concurrent.atomic.AtomicLong.'
import java.util.regex.Matcher; // violation 'Unused import - java.util.regex.Matcher.'
import java.util.regex.Pattern;
import java.util.stream.Stream; // violation 'Unused import - java.util.stream.Stream.'
import java.util.function.Function; // violation 'Unused import - java.util.function.Function.'
import java.util.Optional; // violation 'Unused import - java.util.Optional.'

/// Uses [ConcurrentHashMap], [custom label][LinkedHashMap], and [ArrayDeque][].
/// Also references [Map.Entry#getKey()] and [List#of(BigDecimal, Pattern)].
/// Inline tags: {@link Queue}, {@linkplain Set label}, {@value TimeUnit#SECONDS}.
///
/// Inline code `[AtomicInteger]` should be ignored.
///
/// ```java
/// [AtomicLong]
/// ```
///
///     [AtomicBoolean]
///
/// External link [Stream](https://example.com) and defined ref [Properties].
/// Escaped \[Matcher] and image ![Function](https://example.com/img.png).
///
/// [Properties]: https://example.com
///
/// @see LinkedList
public class InputUnusedImportsMarkdownJavadoc {

    // Regular single-line comment [Optional] must not mark Optional as used.

    /// Helper method documentation.
    ///
    /// References [#localHelper(File, Duration...)] and shadowed inner [Locale].
    /// @throws IOException when I/O fails
    /// @exception TimeoutException when timed out
    public void documentedMethod() {
    }

    private void localHelper(File file, Duration... durations) {
    }

    private static final class Locale {
    }
}
