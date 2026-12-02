/*
UnusedImports
processJavadoc = false
violateExecutionOnNonTightHtml = (default)false


*/
package com.puppycrawl.tools.checkstyle.checks.imports.unusedimports;

import java.util.Queue; // violation 'Unused import - java.util.Queue.'
import java.util.concurrent.ConcurrentHashMap; // violation 'Unused import - java.util.concurrent.ConcurrentHashMap.'

/// Uses [ConcurrentHashMap] and {@link Queue}.
public class InputUnusedImportsMarkdownJavadocWithoutProcessJavadoc {
}
