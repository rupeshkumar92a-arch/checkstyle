///////////////////////////////////////////////////////////////////////////////////////////////
// checkstyle: Checks Java source code and other text files for adherence to a set of rules.
// Copyright (C) 2001-2026 the original author or authors.
//
// This library is free software; you can redistribute it and/or
// modify it under the terms of the GNU Lesser General Public
// License as published by the Free Software Foundation; either
// version 2.1 of the License, or (at your option) any later version.
//
// This library is distributed in the hope that it will be useful,
// but WITHOUT ANY WARRANTY; without even the implied warranty of
// MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU
// Lesser General Public License for more details.
//
// You should have received a copy of the GNU Lesser General Public
// License along with this library; if not, write to the Free Software
// Foundation, Inc., 59 Temple Place, Suite 330, Boston, MA  02111-1307  USA
///////////////////////////////////////////////////////////////////////////////////////////////

package com.puppycrawl.tools.checkstyle.checks.imports;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.puppycrawl.tools.checkstyle.FileStatefulCheck;
import com.puppycrawl.tools.checkstyle.api.DetailAST;
import com.puppycrawl.tools.checkstyle.api.DetailNode;
import com.puppycrawl.tools.checkstyle.api.FullIdent;
import com.puppycrawl.tools.checkstyle.api.JavadocCommentsTokenTypes;
import com.puppycrawl.tools.checkstyle.api.TokenTypes;
import com.puppycrawl.tools.checkstyle.checks.javadoc.AbstractJavadocCheck;
import com.puppycrawl.tools.checkstyle.utils.CommonUtil;
import com.puppycrawl.tools.checkstyle.utils.JavadocUtil;
import com.puppycrawl.tools.checkstyle.utils.TokenUtil;

/**
 * <div>
 * Checks for unused import statements. An import statement
 * is considered unused if:
 * </div>
 *
 * <ul>
 * <li>
 * It is not referenced in the file. The algorithm does not support wild-card
 * imports like {@code import java.io.*;}. Most IDE's provide very sophisticated
 * checks for imports that handle wild-card imports.
 * </li>
 * <li>
 * The class imported is from the {@code java.lang} package. For example
 * importing {@code java.lang.String}.
 * </li>
 * <li>
 * The class imported is from the same package.
 * </li>
 * <li>
 * A static method is imported when used as method reference. In that case,
 * only the type needs to be imported and that's enough to resolve the method.
 * </li>
 * <li>
 * <b>Optionally:</b> it is referenced in Javadoc comments. This check is on by
 * default, but it is considered bad practice to introduce a compile-time
 * dependency for documentation purposes only. As an example, the import
 * {@code java.util.Set} would be considered referenced with the Javadoc
 * comment {@code {@link Set}}. The alternative to avoid introducing a compile-time
 * dependency would be to write the Javadoc comment as {@code {@link Set}}.
 * </li>
 * </ul>
 *
 * <p>
 * The main limitation of this check is handling the cases where:
 * </p>
 * <ul>
 * <li>
 * An imported type has the same name as a declaration, such as a member variable.
 * </li>
 * <li>
 * There are two or more static imports with the same method name
 * (javac can distinguish imports with same name but different parameters, but checkstyle can not
 * due to <a href="https://checkstyle.org/writingchecks.html#Limitations">limitation.</a>)
 * </li>
 * <li>
 * Module import declarations are used. Checkstyle does not resolve modules and therefore cannot
 * determine which packages or types are brought into scope by an {@code import module} declaration.
 * See <a href="https://checkstyle.org/writingchecks.html#Limitations">limitations.</a>
 * </li>
 * </ul>
 *
 * @since 3.0
 */
@FileStatefulCheck
@SuppressWarnings("UnrecognisedJavadocTag")
public class UnusedImportsCheck extends AbstractJavadocCheck {

    /**
     * A key is pointing to the warning message text in "messages.properties"
     * file.
     */
    public static final String MSG_KEY = "import.unused";

    /** Regexp pattern to match java.lang package. */
    private static final Pattern JAVA_LANG_PACKAGE_PATTERN =
        CommonUtil.createPattern("^java\\.lang\\.[a-zA-Z]+$");

    /** Suffix for the star import. */
    private static final String STAR_IMPORT_SUFFIX = ".*";

    /** Prefix for wildcard extends bound. */
    private static final String WILDCARD_EXTENDS_PREFIX = "? extends ";

    /** Prefix for wildcard super bound. */
    private static final String WILDCARD_SUPER_PREFIX = "? super ";

    /** Pattern for a valid Java identifier (parameter name). */
    private static final Pattern PARAM_NAME_PATTERN =
            Pattern.compile("[a-zA-Z_$][a-zA-Z0-9_$]*");

    /** Pattern matching a Markdown fenced code block delimiter. */
    private static final Pattern FENCE_PATTERN =
            Pattern.compile("^[ \\t]{0,3}(`{3,}|~{3,})(.*)$");

    /** Pattern matching a Markdown link reference definition. */
    private static final Pattern LINK_REF_DEF_PATTERN =
            Pattern.compile("^[ \\t]{0,3}\\[([^\\]]+)]:\\s*\\S.*");

    /** Pattern matching Javadoc inline tags that reference types. */
    private static final Pattern INLINE_TAG_PATTERN =
            Pattern.compile("\\{@(?:link|linkplain|value)\\s+([^}]+)}");

    /** Pattern matching Javadoc {@code @throws} or {@code @exception} tags. */
    private static final Pattern BLOCK_TAG_EXCEPTION_PATTERN =
            Pattern.compile("(?m)^[ \\t]*@(?:throws|exception)[ \\t]+([\\w.$]+)");

    /** Pattern matching Javadoc {@code @see} tags with a type/member reference. */
    private static final Pattern BLOCK_TAG_SEE_PATTERN =
            Pattern.compile("(?m)^[ \\t]*@see[ \\t]+([^\\s\"<\\[][^\\n]*)");

    /** Suffix for array types. */
    private static final String ARRAY_BRACKETS = "[]";

    /** Suffix for varargs parameter types. */
    private static final String VARARGS_SUFFIX = "...";

    /** Minimum leading spaces for a Markdown indented code block. */
    private static final int INDENTED_CODE_MIN_SPACES = 4;

    /** Set of the imports. */
    private final Set<FullIdent> imports = new HashSet<>();

    /** Control whether to process Javadoc comments. */
    private boolean processJavadoc = true;

    /**
     * The scope is being processed.
     * Types declared in a scope can shadow imported types.
     */
    private Frame currentFrame;

    /**
     * Creates a new {@code UnusedImportsCheck} instance.
     */
    public UnusedImportsCheck() {
        // no code by default
    }

    /**
     * Setter to control whether to process Javadoc comments.
     *
     * @param value Flag for processing Javadoc comments.
     * @since 5.4
     */
    public void setProcessJavadoc(boolean value) {
        processJavadoc = value;
    }

    /**
     * Setter to control when to print violations if the Javadoc being examined by this check
     * violates the tight html rules defined at
     * <a href="https://checkstyle.org/writingjavadocchecks.html#Tight-HTML_rules">
     *     Tight-HTML Rules</a>.
     *
     * @param shouldReportViolation value to which the field shall be set to
     * @since 8.3
     * @propertySince 13.4.0
     */
    @Override
    public void setViolateExecutionOnNonTightHtml(boolean shouldReportViolation) {
        super.setViolateExecutionOnNonTightHtml(shouldReportViolation);
    }

    @Override
    public void beginTree(DetailAST rootAST) {
        super.beginTree(rootAST);
        currentFrame = Frame.compilationUnit();
        imports.clear();
    }

    @Override
    public void finishTree(DetailAST rootAST) {
        currentFrame.finish();
        // loop over all the imports to see if referenced.
        imports.stream()
            .filter(imprt -> isUnusedImport(imprt.getText()))
            .forEach(imprt -> log(imprt.getDetailAst(), MSG_KEY, imprt.getText()));
    }

    @Override
    public int[] getRequiredJavadocTokens() {
        return new int[] {
            JavadocCommentsTokenTypes.REFERENCE,
            JavadocCommentsTokenTypes.PARAMETER_TYPE,
            JavadocCommentsTokenTypes.THROWS_BLOCK_TAG,
            JavadocCommentsTokenTypes.EXCEPTION_BLOCK_TAG,
        };
    }

    @Override
    public int[] getDefaultJavadocTokens() {
        return getRequiredJavadocTokens();
    }

    @Override
    public void visitJavadocToken(DetailNode ast) {
        switch (ast.getType()) {
            case JavadocCommentsTokenTypes.REFERENCE -> processReference(ast);
            case JavadocCommentsTokenTypes.PARAMETER_TYPE -> processParameterType(ast);
            case JavadocCommentsTokenTypes.THROWS_BLOCK_TAG,
                 JavadocCommentsTokenTypes.EXCEPTION_BLOCK_TAG -> processException(ast);
            default -> throw new IllegalArgumentException("Unknown javadoc token type " + ast);
        }

    }

    @Override
    public int[] getDefaultTokens() {
        return getRequiredTokens();
    }

    @Override
    public int[] getAcceptableTokens() {
        return getRequiredTokens();
    }

    @Override
    public int[] getRequiredTokens() {
        return new int[] {
            TokenTypes.IDENT,
            TokenTypes.IMPORT,
            TokenTypes.STATIC_IMPORT,
            // Tokens for creating a new frame
            TokenTypes.OBJBLOCK,
            TokenTypes.SLIST,
            // Javadoc
            TokenTypes.BLOCK_COMMENT_BEGIN,
            TokenTypes.SINGLE_LINE_COMMENT,
        };
    }

    @Override
    public void visitToken(DetailAST ast) {
        switch (ast.getType()) {
            case TokenTypes.IDENT -> processIdent(ast);
            case TokenTypes.IMPORT -> processImport(ast);
            case TokenTypes.STATIC_IMPORT -> processStaticImport(ast);
            case TokenTypes.OBJBLOCK, TokenTypes.SLIST -> currentFrame = currentFrame.push();
            case TokenTypes.BLOCK_COMMENT_BEGIN -> {
                if (processJavadoc) {
                    super.visitToken(ast);
                }
            }
            case TokenTypes.SINGLE_LINE_COMMENT -> {
                if (processJavadoc && MarkdownReferenceExtractor.isStartOfMarkdownComment(ast)) {
                    processMarkdownComment(ast);
                }
            }
            default -> throw new IllegalArgumentException("Unknown token type " + ast);
        }
    }

    @Override
    public void leaveToken(DetailAST ast) {
        if (TokenUtil.isOfType(ast, TokenTypes.OBJBLOCK, TokenTypes.SLIST)) {
            currentFrame = currentFrame.pop();
        }
    }

    /**
     * Checks whether an import is unused.
     *
     * @param imprt an import.
     * @return true if an import is unused.
     */
    private boolean isUnusedImport(String imprt) {
        final Matcher javaLangPackageMatcher = JAVA_LANG_PACKAGE_PATTERN.matcher(imprt);
        return !currentFrame.isReferencedType(CommonUtil.baseClassName(imprt))
            || javaLangPackageMatcher.matches();
    }

    /**
     * Collects references made by IDENT.
     *
     * @param ast the IDENT node to process
     */
    private void processIdent(DetailAST ast) {
        final DetailAST parent = ast.getParent();
        final int parentType = parent.getType();

        // Ignore IDENTs that are part of the import statement itself
        final boolean collect = parentType != TokenTypes.IMPORT
                && parentType != TokenTypes.STATIC_IMPORT;

        if (collect) {
            final boolean isClassOrMethod = parentType == TokenTypes.DOT
                || parentType == TokenTypes.METHOD_DEF || parentType == TokenTypes.METHOD_REF;

            if (TokenUtil.isTypeDeclaration(parentType)) {
                currentFrame.addDeclaredType(ast.getText());
            }
            else if (!isClassOrMethod || isQualifiedIdentifier(ast)) {
                currentFrame.addReferencedType(ast.getText());
            }
        }
    }

    /**
     * Checks whether ast is a fully qualified identifier.
     *
     * @param ast to check
     * @return true if given ast is a fully qualified identifier
     */
    private static boolean isQualifiedIdentifier(DetailAST ast) {
        final DetailAST parent = ast.getParent();
        final int parentType = parent.getType();

        final boolean isQualifiedIdent = parentType == TokenTypes.DOT
                && !TokenUtil.isOfType(ast.getPreviousSibling(), TokenTypes.DOT)
                && ast.getNextSibling() != null;
        final boolean isQualifiedIdentFromMethodRef = parentType == TokenTypes.METHOD_REF
                && ast.getNextSibling() != null;
        return isQualifiedIdent || isQualifiedIdentFromMethodRef;
    }

    /**
     * Collects the details of imports.
     *
     * @param ast node containing the import details
     */
    private void processImport(DetailAST ast) {
        final FullIdent name = FullIdent.createFullIdentBelow(ast);
        if (!name.getText().endsWith(STAR_IMPORT_SUFFIX)) {
            imports.add(name);
        }
    }

    /**
     * Collects the details of static imports.
     *
     * @param ast node containing the static import details
     */
    private void processStaticImport(DetailAST ast) {
        final FullIdent name =
            FullIdent.createFullIdent(
                ast.getFirstChild().getNextSibling());
        if (!name.getText().endsWith(STAR_IMPORT_SUFFIX)) {
            imports.add(name);
        }
    }

    /**
     * Processes a Javadoc reference to record referenced types.
     *
     * @param ast the Javadoc reference node
     */
    private void processReference(DetailNode ast) {
        final String referenceText = topLevelType(ast.getFirstChild().getText());
        currentFrame.addReferencedType(referenceText);
    }

    /**
     * Processes a Javadoc parameter type tag to record referenced type.
     *
     * @param ast the Javadoc parameter type node
     */
    private void processParameterType(DetailNode ast) {
        addReferencedTypesFromType(ast.getText());
    }

    /**
     * Registers all type names referenced in a type string.
     * Handles generic type arguments, wildcard bounds, and array suffixes.
     *
     * @param type the type string to process
     */
    private void addReferencedTypesFromType(String type) {
        String currentType = type;
        if (currentType.startsWith(WILDCARD_EXTENDS_PREFIX)) {
            currentType = currentType.substring(WILDCARD_EXTENDS_PREFIX.length());
        }
        else if (currentType.startsWith(WILDCARD_SUPER_PREFIX)) {
            currentType = currentType.substring(WILDCARD_SUPER_PREFIX.length());
        }
        else {
            currentType = stripTrailingParameterName(currentType);
        }
        if (currentType.endsWith(ARRAY_BRACKETS)) {
            currentType = currentType.substring(0, currentType.length() - ARRAY_BRACKETS.length());
        }
        String outerType = stripTypeArguments(currentType);
        outerType = stripTrailingGt(outerType);
        outerType = topLevelType(outerType);
        currentFrame.addReferencedType(outerType);
        final int openIndex = currentType.indexOf('<');
        if (openIndex != -1) {
            final int closeIndex = findMatchingCloseAngle(currentType, openIndex);
            if (closeIndex != -1) {
                final String typeArgs = currentType.substring(openIndex + 1, closeIndex);
                for (String arg : splitTypeArguments(typeArgs)) {
                    addReferencedTypesFromType(arg);
                }
            }
        }
    }

    /**
     * Processes a Javadoc throws or exception tag to record referenced type.
     *
     * @param ast the Javadoc throws or exception node
     */
    private void processException(DetailNode ast) {
        final DetailNode ident =
                JavadocUtil.findFirstToken(ast, JavadocCommentsTokenTypes.IDENTIFIER);
        if (ident != null) {
            currentFrame.addReferencedType(ident.getText());
        }
    }

    /**
     * If the given type string contains "." (e.g. "Map.Entry"), returns the
     * top level type (e.g. "Map"), as that is what must be imported for the
     * type to resolve. Otherwise, returns the type as-is.
     *
     * @param type A possibly qualified type name
     * @return The simple name of the top level type
     */
    private static String topLevelType(String type) {
        String result = type;
        final int dotIndex = type.indexOf('.');
        if (dotIndex != -1) {
            result = type.substring(0, dotIndex);
        }
        return result;
    }

    /**
     * Strips generic type arguments from a type string.
     *
     * @param type A type string possibly containing type arguments
     * @return The type string with type arguments removed
     */
    private static String stripTypeArguments(final String type) {
        final int index = type.indexOf('<');
        final String result;
        if (index == -1) {
            result = type;
        }
        else {
            result = type.substring(0, index);
        }
        return result;
    }

    /**
     * Strips trailing {@code >} characters from a type string.
     * This handles tokenization artifacts where the closing angle bracket
     * of an enclosing generic is attached to the last parameter type.
     *
     * @param type A type string possibly ending with {@code >}
     * @return The type string with trailing {@code >} characters removed
     */
    private static String stripTrailingGt(String type) {
        String result = type;
        while (result.endsWith(">")) {
            result = result.substring(0, result.length() - 1);
        }
        return result;
    }

    /**
     * Strips a trailing parameter name (e.g. &quot;outputTarget&quot; in
     * &quot;Result outputTarget&quot;) from a type token when the
     * Javadoc lexer merges the type and parameter name into a
     * single PARAMETER_TYPE token.
     *
     * <p>Only strips if the substring after the last space is a valid
     * Java identifier, which is true for a parameter name but false
     * for generic content such as {@code BigDecimal>} in
     * {@code Class<? extends BigDecimal>}.</p>
     *
     * @param type the raw token text
     * @return the type portion with any trailing parameter name removed
     */
    private static String stripTrailingParameterName(String type) {
        final int lastSpace = type.lastIndexOf(' ');
        String result = type;
        if (lastSpace != -1) {
            final String after = type.substring(lastSpace + 1);
            if (PARAM_NAME_PATTERN.matcher(after).matches()) {
                result = type.substring(0, lastSpace);
            }
        }
        return result;
    }

    /**
     * Finds the matching close angle bracket for the angle bracket at the given index.
     * Correctly handles nested angle brackets by tracking depth.
     *
     * @param str the string to search in
     * @param openIndex the index of the opening angle bracket
     * @return the index of the matching close angle bracket, or -1 if not found
     */
    private static int findMatchingCloseAngle(String str, int openIndex) {
        int depth = 0;
        int result = -1;
        for (int idx = openIndex; idx < str.length(); idx++) {
            if (str.charAt(idx) == '<') {
                depth++;
            }
            else if (str.charAt(idx) == '>') {
                depth--;
                if (depth == 0) {
                    result = idx;
                    break;
                }
            }
        }
        return result;
    }

    /**
     * Splits a type argument string into individual type argument strings.
     * Comma handling is deferred to a follow-up issue that absorbs commas into
     * PARAMETER_TYPE; currently commas are token boundaries so only one type
     * argument ever appears here.
     *
     * @param typeArgs the type argument string (content between angle brackets)
     * @return the list of individual type argument strings
     */
    private static List<String> splitTypeArguments(String typeArgs) {
        final List<String> result = new ArrayList<>();
        result.add(typeArgs);
        return result;
    }

    /**
     * Processes a contiguous block of {@code ///} Markdown Javadoc comments starting at the
     * given node and records all referenced types in the current frame.
     *
     * @param firstComment the first {@code ///} comment node in the block
     */
    private void processMarkdownComment(DetailAST firstComment) {
        final List<String> references = MarkdownReferenceExtractor.extractReferences(firstComment);
        for (String reference : references) {
            processMarkdownReference(reference);
        }
    }

    /**
     * Parses a JEP 467 / Javadoc reference (such as {@code Type}, {@code Outer.Inner#member},
     * or {@code Type#method(Arg1, Arg2)}) and records all referenced top-level types.
     *
     * @param reference the reference text
     */
    private void processMarkdownReference(String reference) {
        final String trimmed = reference.trim();
        final int hashIndex = trimmed.indexOf('#');
        if (hashIndex == -1) {
            addMarkdownTypeReference(trimmed);
        }
        else {
            final String typePart = trimmed.substring(0, hashIndex).trim();
            if (!typePart.isEmpty()) {
                addMarkdownTypeReference(typePart);
            }
            final String memberPart = trimmed.substring(hashIndex + 1).trim();
            processMemberParameters(memberPart);
        }
    }

    /**
     * Extracts and records parameter type references from a member signature such as
     * {@code method(Arg1, Arg2...)}.
     *
     * @param memberPart the member part after {@code #}
     */
    private void processMemberParameters(String memberPart) {
        final int openParen = memberPart.indexOf('(');
        final int closeParen = memberPart.lastIndexOf(')');
        if (openParen != -1 && closeParen > openParen) {
            final String params = memberPart.substring(openParen + 1, closeParen).trim();
            if (!params.isEmpty()) {
                for (String param : MarkdownReferenceExtractor.splitMethodParameters(params)) {
                    String cleanParam = param.trim();
                    if (cleanParam.endsWith(VARARGS_SUFFIX)) {
                        cleanParam = cleanParam.substring(
                                0, cleanParam.length() - VARARGS_SUFFIX.length()).trim();
                    }
                    if (!cleanParam.isEmpty()) {
                        addReferencedTypesFromType(cleanParam);
                    }
                }
            }
        }
    }

    /**
     * Records a type reference from a Markdown reference, stripping any trailing array brackets.
     *
     * @param typePart the type portion of a reference
     */
    private void addMarkdownTypeReference(String typePart) {
        String cleanType = typePart;
        while (cleanType.endsWith(ARRAY_BRACKETS)) {
            cleanType = cleanType.substring(
                    0, cleanType.length() - ARRAY_BRACKETS.length()).trim();
        }
        if (!cleanType.isEmpty()) {
            currentFrame.addReferencedType(topLevelType(cleanType));
        }
    }

    /**
     * Extracts type and member reference strings from contiguous JEP 467 {@code ///}
     * Markdown Javadoc comment blocks.
     */
    private static final class MarkdownReferenceExtractor {

        /**
         * Utility class constructor.
         */
        private MarkdownReferenceExtractor() {
            // utility class
        }

        /**
         * Checks whether the given AST node is a JEP 467 Markdown comment line ({@code ///}).
         *
         * @param ast the AST node to check
         * @return {@code true} if the node is a {@code ///} single-line comment
         */
        private static boolean isMarkdownComment(DetailAST ast) {
            return ast != null
                    && ast.getType() == TokenTypes.SINGLE_LINE_COMMENT
                    && ast.getFirstChild().getText().startsWith("/");
        }

        /**
         * Checks whether the given node is the first line of a contiguous Markdown comment block.
         *
         * @param ast the single-line comment node
         * @return {@code true} if it starts a new Markdown comment block
         */
        /* package */ static boolean isStartOfMarkdownComment(DetailAST ast) {
            final DetailAST prev = ast.getPreviousSibling();
            return isMarkdownComment(ast)
                    && (!isMarkdownComment(prev) || prev.getLineNo() != ast.getLineNo() - 1);
        }

        /**
         * Extracts all type/member reference strings from a contiguous block of {@code ///}
         * Markdown Javadoc comments starting at {@code firstComment}.
         *
         * @param firstComment the first {@code ///} comment node in the block
         * @return the list of extracted reference strings
         */
        /* package */ static List<String> extractReferences(DetailAST firstComment) {
            final List<String> rawLines = collectMarkdownLines(firstComment);
            final List<String> normalizedLines = stripCommonIndent(rawLines);
            final Set<String> linkRefDefs = new HashSet<>();
            final String nonCodeText = extractNonCodeText(normalizedLines, linkRefDefs);
            final String strippedText = stripInlineCodeSpans(nonCodeText);
            final List<String> references = new ArrayList<>();
            extractJavadocTagsFromMarkdown(strippedText, references);
            extractMarkdownLinks(strippedText, linkRefDefs, references);
            return references;
        }

        /**
         * Collects raw line contents (after {@code ///} and without trailing line breaks) for a
         * contiguous block of {@code ///} comments.
         *
         * @param firstComment the first {@code ///} comment node
         * @return the list of raw line contents
         */
        private static List<String> collectMarkdownLines(DetailAST firstComment) {
            final List<String> lines = new ArrayList<>();
            DetailAST current = firstComment;
            int expectedLine = firstComment.getLineNo();
            while (isMarkdownComment(current) && current.getLineNo() == expectedLine) {
                String content = current.getFirstChild().getText().substring(1);
                content = stripTrailingNewlines(content);
                lines.add(content);
                expectedLine++;
                current = current.getNextSibling();
            }
            return lines;
        }

        /**
         * Strips trailing {@code \r} and {@code \n} characters from a comment line.
         *
         * @param text the line text
         * @return the line without trailing line breaks
         */
        private static String stripTrailingNewlines(String text) {
            int end = text.length();
            while (end > 0 && (text.charAt(end - 1) == '\n' || text.charAt(end - 1) == '\r')) {
                end--;
            }
            return text.substring(0, end);
        }

        /**
         * Strips the common leading horizontal whitespace across non-blank lines, per JEP 467.
         *
         * @param lines the raw Markdown comment lines
         * @return the lines with common leading whitespace removed
         */
        private static List<String> stripCommonIndent(Collection<String> lines) {
            int minIndent = Integer.MAX_VALUE;
            for (String line : lines) {
                if (!line.isBlank()) {
                    int indent = 0;
                    while (indent < line.length()
                            && (line.charAt(indent) == ' ' || line.charAt(indent) == '\t')) {
                        indent++;
                    }
                    if (indent < minIndent) {
                        minIndent = indent;
                    }
                }
            }
            final List<String> result = new ArrayList<>(lines.size());
            final int strip;
            if (minIndent == Integer.MAX_VALUE) {
                strip = 0;
            }
            else {
                strip = minIndent;
            }
            for (String line : lines) {
                if (line.length() <= strip) {
                    result.add("");
                }
                else {
                    result.add(line.substring(strip));
                }
            }
            return result;
        }

        /**
         * Filters out fenced code blocks, indented code blocks, and link reference definitions,
         * recording defined link labels in {@code linkRefDefs}.
         *
         * @param lines the normalized Markdown lines
         * @param linkRefDefs set populated with lower-cased link reference definition labels
         * @return the remaining prose and Javadoc tag text joined by newlines
         */
        private static String extractNonCodeText(List<String> lines, Set<String> linkRefDefs) {
            final StringBuilder builder = new StringBuilder();
            char fenceChar = '\0';
            int fenceLength = 0;
            boolean prevBlank = true;
            boolean inIndentedCode = false;

            for (String line : lines) {
                if (fenceChar == '\0') {
                    final Matcher openMatcher = FENCE_PATTERN.matcher(line);
                    if (openMatcher.matches() && isValidFenceInfo(openMatcher)) {
                        fenceChar = openMatcher.group(1).charAt(0);
                        fenceLength = openMatcher.group(1).length();
                        inIndentedCode = false;
                    }
                    else if (line.isBlank()) {
                        builder.append('\n');
                        prevBlank = true;
                    }
                    else if (isIndentedCodeLine(line) && (prevBlank || inIndentedCode)) {
                        inIndentedCode = true;
                        prevBlank = false;
                    }
                    else {
                        inIndentedCode = false;
                        prevBlank = false;
                        appendNonCodeLine(line, linkRefDefs, builder);
                    }
                }
                else if (isClosingFence(line, fenceChar, fenceLength)) {
                    fenceChar = '\0';
                    fenceLength = 0;
                    prevBlank = false;
                }
            }
            return builder.toString();
        }

        /**
         * Records a link reference definition or appends a prose/tag line to {@code builder}.
         *
         * @param line the non-code line
         * @param linkRefDefs set populated with lower-cased link reference definition labels
         * @param builder the output builder for prose and Javadoc tags
         */
        private static void appendNonCodeLine(
                String line, Set<String> linkRefDefs, StringBuilder builder) {
            final Matcher defMatcher = LINK_REF_DEF_PATTERN.matcher(line);
            if (defMatcher.matches()) {
                linkRefDefs.add(defMatcher.group(1).trim().toLowerCase(Locale.ROOT));
            }
            else {
                builder.append(line).append('\n');
            }
        }

        /**
         * Checks whether a line closes the currently open fenced code block.
         *
         * @param line the line to check
         * @param fenceChar the opening fence character
         * @param fenceLength the opening fence length
         * @return {@code true} if the line closes the fence
         */
        private static boolean isClosingFence(String line, char fenceChar, int fenceLength) {
            final Matcher closeMatcher = FENCE_PATTERN.matcher(line);
            return closeMatcher.matches()
                    && closeMatcher.group(1).charAt(0) == fenceChar
                    && closeMatcher.group(1).length() >= fenceLength
                    && closeMatcher.group(2).isBlank();
        }

        /**
         * Validates a Markdown code fence opening (backtick fences cannot contain backticks
         * in info).
         *
         * @param fenceMatcher the matched fence pattern
         * @return {@code true} if the line opens a valid fenced code block
         */
        private static boolean isValidFenceInfo(MatchResult fenceMatcher) {
            final char fenceChar = fenceMatcher.group(1).charAt(0);
            final String info = fenceMatcher.group(2);
            return fenceChar != '`' || info.indexOf('`') == -1;
        }

        /**
         * Checks whether a line has at least 4 leading spaces or a leading tab.
         *
         * @param line the line to check
         * @return {@code true} if indented as a Markdown code block
         */
        private static boolean isIndentedCodeLine(String line) {
            int spaces = 0;
            boolean result = false;
            for (int idx = 0; idx < line.length(); idx++) {
                final char ch = line.charAt(idx);
                if (ch == ' ') {
                    spaces++;
                    if (spaces >= INDENTED_CODE_MIN_SPACES) {
                        result = true;
                        break;
                    }
                }
                else if (ch == '\t') {
                    result = true;
                    break;
                }
                else {
                    break;
                }
            }
            return result;
        }

        /**
         * Replaces Markdown inline code spans ({@code `...`}) with spaces so code examples are not
         * treated as type references.
         *
         * @param text the non-code Markdown text
         * @return the text with inline code spans replaced by spaces
         */
        private static String stripInlineCodeSpans(String text) {
            final int length = text.length();
            final StringBuilder result = new StringBuilder(length);
            int idx = 0;
            while (idx < length) {
                final char ch = text.charAt(idx);
                if (ch == '\\' && idx + 1 < length) {
                    result.append(text, idx, idx + 2);
                    idx += 2;
                }
                else if (ch == '`') {
                    int ticks = 0;
                    while (idx + ticks < length && text.charAt(idx + ticks) == '`') {
                        ticks++;
                    }
                    final int closeIdx = findMatchingBackticks(text, idx + ticks, ticks);
                    if (closeIdx == -1) {
                        result.append(text, idx, idx + ticks);
                        idx += ticks;
                    }
                    else {
                        result.append(' ');
                        idx = closeIdx + ticks;
                    }
                }
                else {
                    result.append(ch);
                    idx++;
                }
            }
            return result.toString();
        }

        /**
         * Finds the next exact run of {@code count} backticks starting at {@code fromIndex}.
         *
         * @param text the text to search
         * @param fromIndex the starting index
         * @param count the required number of backticks
         * @return the index of the matching backtick run, or -1 if not found
         */
        private static int findMatchingBackticks(String text, int fromIndex, int count) {
            final int length = text.length();
            int idx = fromIndex;
            int result = -1;
            while (idx < length) {
                if (text.charAt(idx) == '`') {
                    int run = 0;
                    while (idx + run < length && text.charAt(idx + run) == '`') {
                        run++;
                    }
                    if (run == count) {
                        result = idx;
                        break;
                    }
                    idx += run;
                }
                else {
                    idx++;
                }
            }
            return result;
        }

        /**
         * Extracts type references from Javadoc inline and block tags inside a Markdown comment.
         *
         * @param text the code-stripped Markdown comment text
         * @param references list to append extracted reference strings to
         */
        private static void extractJavadocTagsFromMarkdown(
                String text, Collection<String> references) {
            final Matcher inlineMatcher = INLINE_TAG_PATTERN.matcher(text);
            while (inlineMatcher.find()) {
                final String tagBody = inlineMatcher.group(1).trim();
                final String reference = extractReferenceBeforeLabel(tagBody);
                if (!reference.isEmpty()) {
                    references.add(reference);
                }
            }
            final Matcher exceptionMatcher = BLOCK_TAG_EXCEPTION_PATTERN.matcher(text);
            while (exceptionMatcher.find()) {
                references.add(exceptionMatcher.group(1));
            }
            final Matcher seeMatcher = BLOCK_TAG_SEE_PATTERN.matcher(text);
            while (seeMatcher.find()) {
                final String reference = extractReferenceBeforeLabel(seeMatcher.group(1).trim());
                if (!reference.isEmpty()) {
                    references.add(reference);
                }
            }
        }

        /**
         * Extracts the reference portion of a Javadoc tag body before any optional label text,
         * keeping parenthesized method parameter lists and generic arguments intact.
         *
         * @param tagBody the tag body text
         * @return the reference string
         */
        private static String extractReferenceBeforeLabel(String tagBody) {
            final int length = tagBody.length();
            int depth = 0;
            int end = length;
            for (int idx = 0; idx < length; idx++) {
                final char ch = tagBody.charAt(idx);
                if (ch == '(' || ch == '<') {
                    depth++;
                }
                else if (depth > 0 && (ch == ')' || ch == '>')) {
                    depth--;
                }
                else if (depth == 0 && Character.isWhitespace(ch)) {
                    end = idx;
                    break;
                }
            }
            return tagBody.substring(0, end).trim();
        }

        /**
         * Extracts type references from JEP 467 Markdown reference links ({@code [Type]},
         * {@code [label][Type]}, {@code [Type][]}).
         *
         * @param text the code-stripped Markdown comment text
         * @param linkRefDefs lower-cased labels of Markdown link reference definitions to ignore
         * @param references list to append extracted reference strings to
         */
        private static void extractMarkdownLinks(
                String text, Set<String> linkRefDefs, Collection<String> references) {
            final int length = text.length();
            int idx = 0;
            while (idx < length) {
                final char ch = text.charAt(idx);
                if (ch == '\\' && idx + 1 < length) {
                    idx += 2;
                }
                else if (ch == '[' && (idx == 0 || text.charAt(idx - 1) != '!')) {
                    idx = extractBracketedLink(text, idx, linkRefDefs, references);
                }
                else {
                    idx++;
                }
            }
        }

        /**
         * Parses a single bracketed Markdown link starting at {@code openIdx} and returns the
         * next index to continue scanning.
         *
         * @param text the code-stripped Markdown comment text
         * @param openIdx the index of {@code [}
         * @param linkRefDefs lower-cased labels of Markdown link reference definitions to ignore
         * @param references list to append extracted reference strings to
         * @return the next index after the processed link
         */
        private static int extractBracketedLink(
                String text, int openIdx, Set<String> linkRefDefs, Collection<String> references) {
            final int closeIdx = findClosingBracket(text, openIdx + 1);
            final int result;
            if (closeIdx == -1) {
                result = openIdx + 1;
            }
            else {
                final String first = text.substring(openIdx + 1, closeIdx).trim();
                final int nextIdx = closeIdx + 1;
                if (nextIdx < text.length() && text.charAt(nextIdx) == '[') {
                    result = extractDoubleBracketLink(
                            text, first, nextIdx, linkRefDefs, references);
                }
                else {
                    if (nextIdx >= text.length() || text.charAt(nextIdx) != '(') {
                        recordMarkdownTargetIfNotDefined(first, linkRefDefs, references);
                    }
                    result = nextIdx;
                }
            }
            return result;
        }

        /**
         * Parses the second bracket pair of a {@code [label][Target]} or {@code [Target][]} link.
         *
         * @param text the code-stripped Markdown comment text
         * @param first the trimmed text from the first bracket pair
         * @param secondOpenIdx the index of the second {@code [}
         * @param linkRefDefs lower-cased labels of Markdown link reference definitions to ignore
         * @param references list to append extracted reference strings to
         * @return the next index after the second bracket pair
         */
        private static int extractDoubleBracketLink(
                String text,
                String first,
                int secondOpenIdx,
                Set<String> linkRefDefs,
                Collection<String> references) {
            final int secondClose = findClosingBracket(text, secondOpenIdx + 1);
            final int result;
            if (secondClose == -1) {
                result = secondOpenIdx;
            }
            else {
                final String second = text.substring(secondOpenIdx + 1, secondClose).trim();
                final String target;
                if (second.isEmpty()) {
                    target = first;
                }
                else {
                    target = second;
                }
                recordMarkdownTargetIfNotDefined(target, linkRefDefs, references);
                result = secondClose + 1;
            }
            return result;
        }

        /**
         * Records a Markdown link target as a reference if it is non-empty and not a Markdown
         * link reference definition.
         *
         * @param target the link target text
         * @param linkRefDefs lower-cased labels of Markdown link reference definitions
         * @param references list to append extracted reference strings to
         */
        private static void recordMarkdownTargetIfNotDefined(
                String target, Set<String> linkRefDefs, Collection<String> references) {
            if (!target.isEmpty() && !linkRefDefs.contains(target.toLowerCase(Locale.ROOT))) {
                references.add(target);
            }
        }

        /**
         * Finds the matching closing bracket {@code ]} starting at {@code fromIndex}.
         *
         * @param text the text to search
         * @param fromIndex the index right after {@code [}
         * @return the index of {@code ]}, or -1 if not found
         */
        private static int findClosingBracket(String text, int fromIndex) {
            final int length = text.length();
            int idx = fromIndex;
            int result = -1;
            while (idx < length) {
                final char ch = text.charAt(idx);
                if (ch == '\\' && idx + 1 < length) {
                    idx += 2;
                }
                else if (ch == '[') {
                    break;
                }
                else if (ch == ']') {
                    result = idx;
                    break;
                }
                else {
                    idx++;
                }
            }
            return result;
        }

        /**
         * Splits a method parameter list on top-level commas (outside generic angle brackets).
         *
         * @param params the parameter list text inside parentheses
         * @return the list of individual parameter strings
         */
        /* package */ static List<String> splitMethodParameters(String params) {
            final List<String> result = new ArrayList<>();
            int angleDepth = 0;
            int start = 0;
            for (int idx = 0; idx < params.length(); idx++) {
                final char ch = params.charAt(idx);
                if (ch == '<') {
                    angleDepth++;
                }
                else if (ch == '>' && angleDepth > 0) {
                    angleDepth--;
                }
                else if (ch == ',' && angleDepth == 0) {
                    result.add(params.substring(start, idx));
                    start = idx + 1;
                }
            }
            result.add(params.substring(start));
            return result;
        }

    }

    /**
     * Holds the names of referenced types and names of declared inner types.
     */
    private static final class Frame {

        /** Parent frame. */
        private final Frame parent;

        /** Nested types declared in the current scope. */
        private final Set<String> declaredTypes;

        /** Set of references - possibly to imports or locally declared types. */
        private final Set<String> referencedTypes;

        /**
         * Private constructor. Use {@link #compilationUnit()} to create a new top-level frame.
         *
         * @param parent the parent frame
         */
        private Frame(Frame parent) {
            this.parent = parent;
            declaredTypes = new HashSet<>();
            referencedTypes = new HashSet<>();
        }

        /**
         * Adds new inner type.
         *
         * @param type the type name
         */
        /* package */ void addDeclaredType(String type) {
            declaredTypes.add(type);
        }

        /**
         * Adds new type reference to the current frame.
         *
         * @param type the type name
         */
        /* package */ void addReferencedType(String type) {
            referencedTypes.add(type);
        }

        /**
         * Adds new inner types.
         *
         * @param types the type names
         */
        /* package */ void addReferencedTypes(Collection<String> types) {
            referencedTypes.addAll(types);
        }

        /**
         * Filters out all references to locally defined types.
         *
         */
        /* package */ void finish() {
            referencedTypes.removeAll(declaredTypes);
        }

        /**
         * Creates new inner frame.
         *
         * @return a new frame.
         */
        /* package */ Frame push() {
            return new Frame(this);
        }

        /**
         * Pulls all referenced types up, except those that are declared in this scope.
         *
         * @return the parent frame
         */
        /* package */ Frame pop() {
            finish();
            parent.addReferencedTypes(referencedTypes);
            return parent;
        }

        /**
         * Checks whether this type name is used in this frame.
         *
         * @param type the type name
         * @return {@code true} if the type is used
         */
        /* package */ boolean isReferencedType(String type) {
            return referencedTypes.contains(type);
        }

        /**
         * Creates a new top-level frame for the compilation unit.
         *
         * @return a new frame.
         */
        /* package */ static Frame compilationUnit() {
            return new Frame(null);
        }

    }

}
