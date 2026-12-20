package copper.loader.version;

import java.util.*;

/**
 * Version filter for {@link GameVersion}, inheriting the expression syntax of {@link SemanticVersionFilter}
 * (comparison operators, caret/tilde, wildcards, hyphen ranges, grouping, and boolean operators).
 *
 * <p>Recognizes three version token forms:
 * <ul>
 *   <li>{@code xxx} ({@code > 4000}): bleeding-edge build number (matches {@link GameVersion.Type#BleedingEdge} only)</li>
 *   <li>{@code xxx.xx} or {@code xxx} ({@code < 4000}): official release version (matches {@link GameVersion.Type#Release} only)</li>
 *   <li>{@code vX}: major game version (matches any {@link GameVersion.Type} by major number)</li>
 * </ul>
 * The two endpoints of a hyphen range ({@code A - B}) must use the same representation form.</p>
 */
public class GameVersionFilter extends SemanticVersionFilter {
    /** Threshold separating official release build numbers ({@code < 4000}) from bleeding-edge build numbers ({@code > 4000}). */
    public static final int BE_BUILD_THRESHOLD = 4000;

    public GameVersionFilter(String rule) {
        if (rule == null || rule.trim().isEmpty()) {
            this.root = v -> true;
        } else {
            GameLexer lexer = new GameLexer(rule.trim());
            GameParser parser = new GameParser(lexer.tokenize());
            this.root = parser.parseExpr();
        }
    }

    @Override
    public boolean check(Version v) {
        if (v instanceof GameVersion)
            return root != null && root.evaluate(v);
        return false;
    }

    protected enum Form {
        ANY, MAJOR, RELEASE, BE
    }

    protected static class GameLexer extends Lexer {
        GameLexer(String input) { super(input); }

        @Override
        protected boolean isVersionChar(char c) {
            return super.isVersionChar(c) || c == 'v' || c == 'V';
        }
    }

    protected static class GameParser extends Parser {
        GameParser(List<Token> tokens) { super(tokens); }

        @Override
        protected Expr buildRule(String op, String verStr) {
            return new GameRule(op, verStr);
        }

        @Override
        protected Expr buildRange(String verA, String verB) {
            GameRule a = new GameRule(">=", verA);
            GameRule b = new GameRule("<=", verB);
            if (a.form == Form.ANY || b.form == Form.ANY || a.form != b.form)
                throw new RuntimeException("cannot mix different game version forms in range: " + verA + " - " + verB);
            return new AndExpr(a, b);
        }
    }

    protected static class GameRule implements Expr {
        Form form;
        SemverRule delegate;

        GameRule(String op, String verStr) {
            if (verStr == null || verStr.isEmpty())
                throw new RuntimeException("empty game version token");

            if (verStr.equals("*") || verStr.equalsIgnoreCase("x")) {
                this.form = Form.ANY;
                this.delegate = new SemverRule(op, "*");
                return;
            }

            // Major version: vX (e.g. v7, v8, v*)
            if (verStr.charAt(0) == 'v' || verStr.charAt(0) == 'V') {
                String num = verStr.substring(1);
                if (num.isEmpty() || num.indexOf('.') >= 0 || (!isWildcard(num) && !isDigits(num)))
                    throw new RuntimeException("invalid major game version: " + verStr);
                this.form = Form.MAJOR;
                this.delegate = new SemverRule(op, num);
                return;
            }

            // Dotted release version: xxx.xx (e.g. 146.1, 154.*)
            if (verStr.indexOf('.') >= 0) {
                String[] parts = verStr.split("\\.", -1);
                if (parts.length != 2 || !isComponent(parts[0]) || !isComponent(parts[1]))
                    throw new RuntimeException("invalid release game version: " + verStr);
                if (isDigits(parts[0]) && Integer.parseInt(parts[0]) >= BE_BUILD_THRESHOLD)
                    throw new RuntimeException("release build number must be < " + BE_BUILD_THRESHOLD + ": " + verStr);
                this.form = Form.RELEASE;
                this.delegate = new SemverRule(op, verStr);
                return;
            }

            // Single integer: > 4000 is BE build, < 4000 is release build
            if (!isDigits(verStr))
                throw new RuntimeException("invalid game version: " + verStr);
            int num = Integer.parseInt(verStr);
            if (num > BE_BUILD_THRESHOLD) {
                this.form = Form.BE;
            } else if (num < BE_BUILD_THRESHOLD) {
                this.form = Form.RELEASE;
            } else {
                throw new RuntimeException("ambiguous game version build number: " + verStr);
            }
            this.delegate = new SemverRule(op, verStr);
        }

        private static boolean isWildcard(String s) {
            return s.equals("*") || s.equalsIgnoreCase("x");
        }

        private static boolean isDigits(String s) {
            if (s.isEmpty())
                return false;
            for (int i = 0; i < s.length(); i++) {
                if (!Character.isDigit(s.charAt(i)))
                    return false;
            }
            return true;
        }

        private static boolean isComponent(String s) {
            return isWildcard(s) || isDigits(s);
        }

        @Override
        public boolean evaluate(Version version) {
            if (!(version instanceof GameVersion gv))
                return false;
            if (form == Form.ANY)
                return true;
            if (form == Form.MAJOR)
                return delegate.evaluate(new SemanticVersion(gv.major, 0, 0));
            if (form == Form.BE) {
                if (gv.type != GameVersion.Type.BleedingEdge)
                    return false;
                return delegate.evaluate(new SemanticVersion(gv.build, 0, 0));
            }
            if (form == Form.RELEASE) {
                if (gv.type != GameVersion.Type.Release)
                    return false;
                return delegate.evaluate(new SemanticVersion(gv.build, gv.revision, 0));
            }
            return false;
        }
    }
}
