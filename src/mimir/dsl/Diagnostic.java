package mimir.dsl;

/** A problem found while loading a policy, with its source position. Immutable. */
public final class Diagnostic implements Comparable<Diagnostic> {

    /** Where the problem was found. */
    public enum Kind {
        /** The text does not match the grammar (lexer or parser). */
        SYNTAX,
        /** The text parses but breaks a language rule (unknown name, wrong unit...). */
        SEMANTIC
    }

    private final Kind kind;
    private final int line;
    private final int column;
    private final String message;

    /**
     * @param kind syntax or semantic
     * @param line 1-based line, requires line &gt;= 1
     * @param column 0-based column, requires column &gt;= 0
     * @param message human-readable description, requires non-null
     * @throws IllegalArgumentException if a precondition is violated
     */
    public Diagnostic(Kind kind, int line, int column, String message) {
        if (kind == null || message == null || line < 1 || column < 0) {
            throw new IllegalArgumentException("invalid diagnostic");
        }
        this.kind = kind;
        this.line = line;
        this.column = column;
        this.message = message;
    }

    /** @return syntax or semantic */
    public Kind kind() { return kind; }

    /** @return 1-based line number */
    public int line() { return line; }

    /** @return 0-based column */
    public int column() { return column; }

    /** @return description of the problem */
    public String message() { return message; }

    @Override
    public int compareTo(Diagnostic o) {
        return line != o.line ? Integer.compare(line, o.line) : Integer.compare(column, o.column);
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof Diagnostic)) {
            return false;
        }
        Diagnostic d = (Diagnostic) o;
        return kind == d.kind && line == d.line && column == d.column && message.equals(d.message);
    }

    @Override
    public int hashCode() {
        return ((kind.hashCode() * 31 + line) * 31 + column) * 31 + message.hashCode();
    }

    /** @return "line L:C kind error: message" */
    @Override
    public String toString() {
        return "line " + line + ":" + column + " " + kind.name().toLowerCase() + " error: " + message;
    }
}
