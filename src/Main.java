import org.antlr.v4.runtime.CharStream;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.Token;

import java.io.IOException;
import java.util.List;

public class Main {

    public static void main(String[] args) throws IOException {
        // 接收一个参数，即文件路径，并将文件内容传给词法分析器
        if (args.length < 1) {
            System.err.println("input path is required");
        }
        String source = args[0];
        CharStream input = CharStreams.fromFileName(source);
        SysYLexer sysYLexer = new SysYLexer(input);

        // 移除默认的ErrorListener，添加自行实现的ErrorListener给SysYLexer
        LexerErrorListener errorListener = new LexerErrorListener();
        sysYLexer.removeErrorListeners();
        sysYLexer.addErrorListener(errorListener);

        // 触发lexer的错误检查并获得所有token
        List<? extends Token> myTokens = sysYLexer.getAllTokens();

        // 打印收到的错误信息或输出所有的token信息
        if (errorListener.hasErrors()) {
            errorListener.printErrors();
        } else {
            for (Token token : myTokens) {
                printToken(token);
            }
        }
    }

    private static void printToken(Token token) {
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

        System.out.printf("%s %s at Line %d.%n", tokenName, text, line);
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
