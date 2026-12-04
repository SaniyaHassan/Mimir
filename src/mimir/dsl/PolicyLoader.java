package mimir.dsl;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.ListTokenSource;
import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Recognizer;
import org.antlr.v4.runtime.Token;

import mimir.dsl.parser.MimirLexer;
import mimir.dsl.parser.MimirParser;

/**
 * Loads policy source text into a {@link Policy}, recovering from errors.
 *
 * Steps: lex the whole text once; split the tokens at every RULE keyword; parse
 * each piece on its own with the singleRule entry point; build the AST of each
 * clean piece; check it semantically. A rule with any lexer, parser or semantic
 * error is reported and left out, and every other rule still loads. Nothing is
 * printed to the console and no exception escapes for bad input.
 */
public final class PolicyLoader {

    private PolicyLoader() {
    }

    /**
     * @param source policy text, non-null
     * @return the valid rules and all diagnostics, sorted by position
     * @throws IllegalArgumentException if source is null
     */
    public static LoadResult load(String source) {
        if (source == null) {
            throw new IllegalArgumentException("null source");
        }
        List<Diagnostic> diagnostics = new ArrayList<>();

        Collector lexErrors = new Collector();
        MimirLexer lexer = new MimirLexer(CharStreams.fromString(source));
        lexer.removeErrorListeners();
        lexer.addErrorListener(lexErrors);
        CommonTokenStream stream = new CommonTokenStream(lexer);
        stream.fill();
        diagnostics.addAll(lexErrors.found);

        List<List<Token>> chunks = split(stream.getTokens());
        List<Rule> rules = new ArrayList<>();
        Set<String> names = new HashSet<>();
        for (int i = 0; i < chunks.size(); i++) {
            List<Token> chunk = chunks.get(i);
            Token next = i + 1 < chunks.size() ? chunks.get(i + 1).get(0) : null;
            boolean lexerProblem = false;
            for (Diagnostic d : lexErrors.found) {
                lexerProblem |= inChunk(d, chunk.get(0), next);
            }
            Rule rule = parseChunk(chunk, diagnostics);
            if (rule == null || lexerProblem) {
                continue;
            }
            List<Diagnostic> semantic = SemanticChecker.check(rule);
            if (!semantic.isEmpty()) {
                diagnostics.addAll(semantic);
            } else if (!names.add(rule.name())) {
                diagnostics.add(new Diagnostic(Diagnostic.Kind.SEMANTIC, rule.line(), 0,
                        "duplicate rule name '" + rule.name() + "'"));
            } else {
                rules.add(rule);
            }
        }
        return new LoadResult(new Policy(rules), diagnostics);
    }

    /**
     * @param file path of a UTF-8 policy file
     * @return the valid rules and all diagnostics
     * @throws IOException if the file cannot be read
     */
    public static LoadResult loadFile(Path file) throws IOException {
        return load(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
    }

    private static List<List<Token>> split(List<Token> tokens) {
        List<List<Token>> chunks = new ArrayList<>();
        List<Token> current = null;
        for (Token t : tokens) {
            if (t.getType() == Token.EOF) {
                break;
            }
            if (current == null || t.getType() == MimirLexer.RULE) {
                current = new ArrayList<>();
                chunks.add(current);
            }
            current.add(t);
        }
        return chunks;
    }

    private static boolean inChunk(Diagnostic d, Token start, Token next) {
        boolean afterStart = d.line() > start.getLine()
                || (d.line() == start.getLine() && d.column() >= start.getCharPositionInLine());
        boolean beforeNext = next == null || d.line() < next.getLine()
                || (d.line() == next.getLine() && d.column() < next.getCharPositionInLine());
        return afterStart && beforeNext;
    }

    private static Rule parseChunk(List<Token> chunk, List<Diagnostic> diagnostics) {
        Collector parseErrors = new Collector();
        MimirParser parser = new MimirParser(new CommonTokenStream(new ListTokenSource(chunk)));
        parser.removeErrorListeners();
        parser.addErrorListener(parseErrors);
        MimirParser.SingleRuleContext tree = parser.singleRule();
        if (!parseErrors.found.isEmpty()) {
            diagnostics.addAll(parseErrors.found);
            return null;
        }
        return new AstBuilder(diagnostics).build(tree.rule_());
    }

    /** Collects syntax errors instead of printing them. */
    private static final class Collector extends BaseErrorListener {
        private final List<Diagnostic> found = new ArrayList<>();

        @Override
        public void syntaxError(Recognizer<?, ?> recognizer, Object offendingSymbol, int line,
                int charPositionInLine, String msg, RecognitionException e) {
            found.add(new Diagnostic(Diagnostic.Kind.SYNTAX, Math.max(1, line), Math.max(0, charPositionInLine), msg));
        }
    }
}
