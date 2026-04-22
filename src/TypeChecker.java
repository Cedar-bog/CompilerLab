import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class TypeChecker extends SysYParserBaseVisitor<TypeChecker.Type> {
    private Scope currentScope;
    private FunctionType currentFunction;
    private boolean hasError = false;
    private final List<String> errorMessages = new ArrayList<>();

    public TypeChecker() {
        currentScope = new Scope(null);
    }

    private void error(int errorType, int line, String msg) {
        errorMessages.add(String.format("Error type %d at Line %d: %s", errorType, line, msg));
        hasError = true;
    }

    public void printErrors() {
        if (errorMessages.isEmpty()) return;
        for (String err : errorMessages)
            System.err.println(err);
    }

    public boolean hasError() { return hasError; }

    private void enterScope() {
        currentScope = new Scope(currentScope);
    }

    private void exitScope() {
        currentScope = currentScope.parent;
    }

    @Override // 常数定义
    public Type visitConstDef(SysYParser.ConstDefContext ctx) {
        String name = ctx.IDENT().getText();
        int line = ctx.IDENT().getSymbol().getLine();

        Type type = IntType.get();

        if (ctx.constExp() != null) {
            for (SysYParser.ConstExpContext constExp : ctx.constExp()) {
                visit(constExp);
                type = new ArrayType(type);
            }
        }

        if (currentScope.containsInCurrentScope(name))
            error(3, line, "重复声明: " + name);
        else currentScope.put(name, type);

        Type initType = visit(ctx.constInitVal());
        if (!type.equals(initType))
            error(5, line, "赋值号两侧类型不匹配");

        return null;
    }

    @Override // 常量初值
    public Type visitConstInitVal(SysYParser.ConstInitValContext ctx) {
        Type type = IntType.get();

        if (ctx.constExp() != null) {
            type = visit(ctx.constExp());
        } else {
            if (ctx.constInitVal() != null) {
                for (SysYParser.ConstInitValContext constInitVal : ctx.constInitVal())
                    type = visit(constInitVal);
            }
            type = new ArrayType(type);
        }

        return type;
    }

    @Override // 变量定义
    public Type visitVarDef(SysYParser.VarDefContext ctx) {
        String name = ctx.IDENT().getText();
        int line = ctx.IDENT().getSymbol().getLine();

        Type type = IntType.get();

        if (ctx.constExp() != null) {
            for (SysYParser.ConstExpContext constExp : ctx.constExp()) {
                visit(constExp);
                type = new ArrayType(type);
            }
        }

        if (currentScope.containsInCurrentScope(name))
            error(3, line, "重复声明: " + name);
        else currentScope.put(name, type);

        if (ctx.initVal() != null) {
            Type initType = visit(ctx.initVal());
            if (!type.equals(initType))
                error(5, line, "赋值号两侧类型不匹配");
        }

        return null;
    }

    @Override // 变量初值
    public Type visitInitVal(SysYParser.InitValContext ctx) {
        Type type = IntType.get();

        if (ctx.exp() != null) {
            type = visit(ctx.exp());
        } else {
            if (ctx.initVal() != null) {
                for (SysYParser.InitValContext initVal : ctx.initVal())
                    type = visit(initVal);
            }
            type = new ArrayType(type);
        }

        return type;
    }

    @Override // 函数定义
    public Type visitFuncDef(SysYParser.FuncDefContext ctx) {
        String name = ctx.IDENT().getText();
        int line = ctx.IDENT().getSymbol().getLine();

        if (currentScope.lookup(name) != null) {
            error(4, line, "重复定义: " + name);
            return null;
        }

        Type returnType = (ctx.funcType().VOID() != null) ? VoidType.get() : IntType.get();

        List<Type> paramTypes = new ArrayList<>();
        List<String> paramNames = new ArrayList<>();
        SysYParser.FuncFParamsContext funcFParams = ctx.funcFParams();

        if (funcFParams != null) {
            for (SysYParser.FuncFParamContext funcFParam : funcFParams.funcFParam()) {
                String paramName = funcFParam.IDENT().getText();
                int paramLine = funcFParam.IDENT().getSymbol().getLine();

                if (paramNames.contains(paramName)) {
                    error(3, paramLine, "重复声明: " + paramName);
                    continue;
                }

                paramNames.add(paramName);
                Type paramType = visit(funcFParam);
                paramTypes.add(paramType);
            }
        }

        FunctionType functionType = new FunctionType(returnType, paramTypes);
        currentScope.put(name, functionType);

        enterScope();
        currentFunction = functionType;

        for (int i = 0; i < paramNames.size(); i++)
            currentScope.put(paramNames.get(i), paramTypes.get(i));

        visit(ctx.block());

        exitScope();
        currentFunction = null;

        return null;
    }

    @Override // 函数形参
    public Type visitFuncFParam(SysYParser.FuncFParamContext ctx) {
        Type type = IntType.get();

        for (int i = 0; i < ctx.L_BRACKT().size(); i++)
            type = new ArrayType(type);

        if (ctx.exp() != null) {
            for (SysYParser.ExpContext exp : ctx.exp())
                visit(exp);
        }

        return type;
    }

    @Override // 语句块
    public Type visitBlock(SysYParser.BlockContext ctx) {
        enterScope();

        if (ctx.blockItem() != null) {
            for (SysYParser.BlockItemContext item : ctx.blockItem())
                visit(item);
        }

        exitScope();

        return null;
    }

    @Override // 语句
    public Type visitStmt(SysYParser.StmtContext ctx) {
        if (ctx.lVal() != null) {
            String name = ctx.lVal().IDENT().getText();
            int line = ctx.lVal().IDENT().getSymbol().getLine();

            Type lValType = visit(ctx.lVal());
            Type expType = visit(ctx.exp());

            if (lValType instanceof FunctionType) {
                error(11, line, "赋值号左侧非变量或数组元素: " + name);
                return null;
            }

            if (!lValType.equals(expType))
                error(5, line, "赋值号两侧类型不匹配");

            return null;
        }

        if (ctx.RETURN() != null) {
            int line = ctx.RETURN().getSymbol().getLine();
            Type returnType = (ctx.exp() == null) ? VoidType.get() : visit(ctx.exp());

            if (!returnType.equals(currentFunction.getReturnType()))
                error(7, line, "返回值类型不匹配");

            return null;
        }

        visitChildren(ctx);
        return null;
    }

    @Override // 表达式
    public Type visitExp(SysYParser.ExpContext ctx) {
        int line = ctx.getStart().getLine();
        if (!ctx.exp().isEmpty()) {
            if (ctx.unaryOp() != null) {
                Type type = visit(ctx.exp(0));
                if (!(type instanceof IntType)) {
                    error(6, line, "运算符需求类型与提供类型不匹配");
                }
                return IntType.get();
            }

            if (ctx.exp().size() == 1)
                return visit(ctx.exp(0));

            for (SysYParser.ExpContext exp : ctx.exp()) {
                Type type = visit(exp);
                if (!(type instanceof IntType)) {
                    error(6, line, "运算符需求类型与提供类型不匹配");
                    return IntType.get();
                }
            }
            return IntType.get();
        }

        if (ctx.lVal() != null)
            return visit(ctx.lVal());

        if (ctx.number() != null)
            return IntType.get();

        String name = ctx.IDENT().getText();

        if (currentScope.lookup(name) == null) {
            error(2, line, "函数未定义: " + name);
            return IntType.get();
        }

        if (!(currentScope.lookup(name) instanceof FunctionType)) {
            error(10, line, "对变量使用函数调用: " + name);
            return IntType.get();
        }

        Type returnType = ((FunctionType) currentScope.lookup(name)).getReturnType();
        List<Type> paramTypes = ((FunctionType) currentScope.lookup(name)).getParamTypes();

        if (ctx.funcRParams() == null && !paramTypes.isEmpty()) {
                error(8, line, "函数参数不适用");
                return returnType;
        }

        SysYParser.FuncRParamsContext funcRParams = ctx.funcRParams();

        List<Type> funcRParam = new ArrayList<>();

        if (funcRParams != null) {
            funcRParam.add(visit(funcRParams.param()));
            if (funcRParams.exp() != null) {
                for (SysYParser.ExpContext exp : funcRParams.exp())
                    funcRParam.add(visit(exp));
            }
        }

        if (paramTypes.size() != funcRParam.size()) {
            error(8, line, "函数参数不适用");
            return returnType;
        }

        for (int i = 0; i < paramTypes.size(); i++) {
            if (!paramTypes.get(i).equals(funcRParam.get(i))) {
                error(8, line, "函数参数不适用");
                return returnType;
            }
        }

        return returnType;
    }

    @Override // 条件表达式
    public Type visitCond(SysYParser.CondContext ctx) {
        if (ctx.exp() != null)
            return visit(ctx.exp());

        for (SysYParser.CondContext cond : ctx.cond()) {
            if (!(visit(cond) instanceof IntType)) {
                int line = cond.getStart().getLine();
                error (6, line, "运算符需求类型与提供类型不匹配");
                return IntType.get();
            }
        }

        return IntType.get();
    }

    @Override // 左值表达式
    public Type visitLVal(SysYParser.LValContext ctx) {
        String name = ctx.IDENT().getText();
        int line = ctx.IDENT().getSymbol().getLine();

        if (currentScope.lookup(name) == null) {
            error(1, line, "变量未声明: " + name);
            return IntType.get();
        }

        Type type = currentScope.lookup(name);

        if (ctx.exp() != null) {
            for (SysYParser.ExpContext exp : ctx.exp()) {
                if (type instanceof IntType) {
                    error(9, line, "对非数组使用下标运算符: " + name);
                    return IntType.get();
                }

                type = ((ArrayType) type).getElementType();

                visit(exp);
            }
        }

        return type;
    }

    @Override // 参数
    public Type visitParam(SysYParser.ParamContext ctx) {
        return visit(ctx.exp());
    }

    @Override // 常量表达式
    public Type visitConstExp(SysYParser.ConstExpContext ctx) {
        return visit(ctx.exp());
    }

    public abstract static class Type {
        public abstract boolean equals(Type other);
    }

    public static class VoidType extends Type {
        private static final VoidType instance = new VoidType();
        private VoidType() {}
        public static VoidType get() { return instance; }

        @Override
        public boolean equals(Type other) {
            return other instanceof VoidType;
        }
    }

    public static class IntType extends Type {
        private static final IntType instance = new IntType();
        private IntType() {}
        public static IntType get() { return instance; }

        @Override
        public boolean equals(Type other) {
            return other instanceof IntType;
        }
    }

    public static class ArrayType extends Type {
        private final Type elementType;

        public ArrayType(Type elementType) {
            this.elementType = elementType;
        }

        public Type getElementType() { return elementType; }

        @Override
        public boolean equals(Type other) {
            if (!(other instanceof ArrayType)) return false;
            ArrayType otherArray = (ArrayType) other;
            return this.elementType.equals(otherArray.elementType);
        }
    }

    public static class FunctionType extends Type {
        private final Type returnType;
        private final List<Type> paramTypes;

        public FunctionType(Type returnType, List<Type> paramTypes) {
            this.returnType = returnType;
            this.paramTypes = paramTypes;
        }

        public Type getReturnType() { return returnType; }
        public List<Type> getParamTypes() { return paramTypes; }

        @Override
        public boolean equals(Type other) {
            if (!(other instanceof FunctionType)) return false;
            FunctionType otherFunc = (FunctionType) other;
            if (!returnType.equals(otherFunc.returnType)) return false;
            if (paramTypes.size() != otherFunc.paramTypes.size()) return false;
            for (int i = 0; i < paramTypes.size(); i++) {
                if (!paramTypes.get(i).equals(otherFunc.paramTypes.get(i))) return false;
            }
            return true;
        }
    }

    public static class Scope {
        public final Scope parent;
        private final Map<String, Type> symbols = new HashMap<>();

        public Scope(Scope parent) {
            this.parent = parent;
        }

        public void put(String name, Type type) {
            symbols.put(name, type);
        }

        public Type lookup(String name) {
            for (Scope scope = this; scope != null; scope = scope.parent) {
                Type type = scope.symbols.get(name);
                if (type != null) return type;
            }
            return null;
        }

        public boolean containsInCurrentScope(String name) {
            return symbols.containsKey(name);
        }
    }
}

