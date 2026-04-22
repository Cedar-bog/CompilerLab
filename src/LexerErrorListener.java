import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Recognizer;
import org.antlr.v4.runtime.Token;

import java.util.ArrayList;
import java.util.List;

public class LexerErrorListener extends BaseErrorListener {
    private final List<String> errors = new ArrayList<>();

    @Override
    public void syntaxError(Recognizer<?, ?> recognizer,
                            Object offendingSymbol,
                            int line,
                            int charPositionInLine,
                            String msg,
                            RecognitionException e) {
        errors.add(String.format("Error type A at Line %d: %s", line, msg));
    }

    public boolean hasErrors() {
        return !errors.isEmpty();
    }

    public void printErrors() {
        for (String error : errors) {
            System.err.println(error);
        }
    }

    public static void printToken(Token token) {
        int type = token.getType();
        String text = token.getText();
        int line = token.getLine();

        // 获取 token 类型的名称
        String tokenName = SysYLexer.VOCABULARY.getSymbolicName(type);
        if (tokenName == null) {
            tokenName = SysYLexer.VOCABULARY.getLiteralName(type);
        }

        // 将整数常量转换为十进制输出
        if (type == SysYLexer.INTEGER_CONST) {
            text = convertToDecimal(text);
        }

        System.err.printf("%s %s at Line %d.%n", tokenName, text, line);
    }

    private static String convertToDecimal(String literal) {
        if (literal.startsWith("0x") || literal.startsWith("0X"))
            return Long.toString(Long.parseUnsignedLong(
                    literal.substring(2), 16)); // 十六进制
        else if (literal.startsWith("0") && literal.length() > 1)
            return Long.toString(Long.parseLong(literal, 8)); // 八进制
        else return literal; // 十进制
    }
}
