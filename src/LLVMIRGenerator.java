import kotlin.Pair;
import org.bytedeco.llvm.LLVM.LLVMModuleRef;
import org.llvm4j.llvm4j.*;
import org.llvm4j.llvm4j.Module;
import org.llvm4j.optional.Option;

import java.io.File;
import java.util.*;

public class LLVMIRGenerator extends SysYParserBaseVisitor<Value> {
    private final Context context = new Context();
    private final Module module = context.newModule("module");
    private final IRBuilder builder = context.newIRBuilder();
    private final IntegerType i32 = context.getInt32Type();
    private final VoidType voidType = context.getVoidType();
    private final ConstantInt zero = i32.getConstant(0, false);

    private Function currentFunction = null;
    private Boolean currentBlockIsClosed = false;

    private final SymbolTable symbolTable = new SymbolTable();
    private final Deque<LoopContext> loopStack = new ArrayDeque<>();

    public LLVMIRGenerator() {}

    public LLVMModuleRef getModuleRef() {
        return module.getRef();
    }

    public void optimize() {
        boolean changed;
        do {
            changed = ConstantPropagation.run(module);
            changed |= UnusedVariableElimination.run(module);
            changed |= DeadCodeElimination.run(module);
        } while (changed);
    }

    public void dump(String outputPath) {
        module.dump(Option.of(new File(outputPath)));
    }

    @Override // 常数定义
    public Value visitConstDef(SysYParser.ConstDefContext ctx) {
        String name = ctx.IDENT().getText();

        if (symbolTable.scopeStack.isEmpty()) {
            GlobalVariable globalVariable = module.addGlobalVariable(name, i32, Option.empty()).unwrap();
            int val = evaluateConstantExp(ctx.constInitVal().constExp().exp());
            globalVariable.setInitializer(i32.getConstant(val, false));
            symbolTable.define(name, globalVariable);
            return globalVariable;
        }

        Value alloca = builder.buildAlloca(i32, Option.of(name));
        symbolTable.define(name, alloca);
        Value initVal = visit(ctx.constInitVal());
        builder.buildStore(alloca, initVal);
        return alloca;
    }

    @Override // 变量声明
    public Value visitVarDef(SysYParser.VarDefContext ctx) {
        String name = ctx.IDENT().getText();

        if (symbolTable.scopeStack.isEmpty()) {
            GlobalVariable globalVariable = module.addGlobalVariable(name, i32, Option.empty()).unwrap();

            if (ctx.ASSIGN() != null) {
                int val = evaluateConstantExp(ctx.initVal().exp());
                globalVariable.setInitializer(i32.getConstant(val, false));
            } else globalVariable.setInitializer(zero);

            symbolTable.define(name, globalVariable);
            return globalVariable;
        }

        Value alloca = builder.buildAlloca(i32, Option.of(name));
        symbolTable.define(name, alloca);
        if (ctx.ASSIGN() != null) {
            Value initVal = visit(ctx.initVal());
            builder.buildStore(alloca, initVal);
        }
        return alloca;
    }

    @Override // 函数定义
    public Value visitFuncDef(SysYParser.FuncDefContext ctx) {
        String name = ctx.IDENT().getText();

        Type returnType = (ctx.funcType().VOID() != null) ? voidType : i32;

        List<Type> paramTypes = new ArrayList<>();
        List<String> paramNames = new ArrayList<>();

        if (ctx.funcFParams() != null) {
            for (SysYParser.FuncFParamContext funcFParamCtx : ctx.funcFParams().funcFParam()) {
                paramTypes.add(i32);
                paramNames.add(funcFParamCtx.IDENT().getText());
            }
        }

        FunctionType functionType = context.getFunctionType(returnType, paramTypes.toArray(new Type[0]), false);
        Function function = module.addFunction(name, functionType);
        symbolTable.define(name, function);
        symbolTable.defineFunction(function, returnType);

        BasicBlock entryBlock = context.newBasicBlock(name + "Entry");
        function.addBasicBlock(entryBlock);
        builder.positionAfter(entryBlock);
        currentBlockIsClosed = false;

        currentFunction = function;
        symbolTable.enterScope();

        for (int i = 0; i < paramNames.size(); i++) {
            String paramName = paramNames.get(i);
            Value paramValue = function.getParameter(i).unwrap();
            Value alloca = builder.buildAlloca(i32, Option.of(paramName));
            builder.buildStore(alloca, paramValue);
            symbolTable.define(paramName, alloca);
        }

        visit(ctx.block());

        symbolTable.exitScope();
        if (!currentBlockIsClosed) {
            builder.buildReturn(Option.empty());
            currentBlockIsClosed = true;
        }

        return function;
    }

    @Override // 语句块
    public Value visitBlock(SysYParser.BlockContext ctx) {
        symbolTable.enterScope();
        for (SysYParser.BlockItemContext item : ctx.blockItem()) {
            if (currentBlockIsClosed) break;
            visit(item);
        }
        symbolTable.exitScope();
        return null;
    }

    @Override // 语句
    public Value visitStmt(SysYParser.StmtContext ctx) {
        if (ctx.lVal() != null) {
            Value lValPtr = visit(ctx.lVal());
            Value rValue = visit(ctx.exp());
            builder.buildStore(lValPtr, rValue);
            return null;
        }

        if (ctx.IF() != null) {
            BasicBlock thenBlock = context.newBasicBlock("if.then");
            BasicBlock endBlock = context.newBasicBlock("if.end");
            BasicBlock elseBlock = ctx.ELSE() != null ?
                    context.newBasicBlock("if.else") : endBlock;

            Value cond = visit(ctx.cond());
            Value condI1 = builder.buildIntCompare(IntPredicate.NotEqual,
                    cond, zero, Option.of("tobool"));
            builder.buildConditionalBranch(condI1, thenBlock, elseBlock);

            currentFunction.addBasicBlock(thenBlock);
            builder.positionAfter(thenBlock);
            currentBlockIsClosed = false;
            visit(ctx.stmt(0));
            boolean thenBlockIsClosed = currentBlockIsClosed;
            if (!thenBlockIsClosed) builder.buildBranch(endBlock);

            boolean elseBlockIsClosed;
            if (ctx.ELSE() != null) {
                currentFunction.addBasicBlock(elseBlock);
                builder.positionAfter(elseBlock);
                currentBlockIsClosed = false;
                visit(ctx.stmt(1));
                elseBlockIsClosed = currentBlockIsClosed;
                if (!elseBlockIsClosed) builder.buildBranch(endBlock);
                else if (thenBlockIsClosed) return null;
            }

            currentFunction.addBasicBlock(endBlock);
            builder.positionAfter(endBlock);
            currentBlockIsClosed = false;

            return null;
        }

        if (ctx.WHILE() != null) {
            BasicBlock condBlock = context.newBasicBlock("while.cond");
            BasicBlock bodyBlock = context.newBasicBlock("while.body");
            BasicBlock endBlock = context.newBasicBlock("while.end");

            builder.buildBranch(condBlock);

            currentFunction.addBasicBlock(condBlock);
            builder.positionAfter(condBlock);
            currentBlockIsClosed = false;
            Value cond = visit(ctx.cond());
            Value condI1 = builder.buildIntCompare(IntPredicate.NotEqual,
                    cond, zero, Option.of("tobool"));
            builder.buildConditionalBranch(condI1, bodyBlock, endBlock);

            currentFunction.addBasicBlock(bodyBlock);
            builder.positionAfter(bodyBlock);
            currentBlockIsClosed = false;

            loopStack.push(new LoopContext(condBlock, endBlock));
            visit(ctx.stmt(0));
            if (!currentBlockIsClosed) {
                builder.buildBranch(condBlock);
                currentBlockIsClosed = true;
            }
            loopStack.pop();

            currentFunction.addBasicBlock(endBlock);
            builder.positionAfter(endBlock);
            currentBlockIsClosed = false;

            return null;
        }

        if (ctx.BREAK() != null) {
            LoopContext loopContext = loopStack.peek();
            if (loopContext != null) builder.buildBranch(loopContext.nextBlock);
            currentBlockIsClosed = true;
            return null;
        }

        if (ctx.CONTINUE() != null) {
            LoopContext loopContext = loopStack.peek();
            if (loopContext != null) builder.buildBranch(loopContext.condBlock);
            currentBlockIsClosed = true;
            return null;
        }

        if (ctx.RETURN() != null) {
            if (ctx.exp() != null) {
                Value exp = visit(ctx.exp());
                builder.buildReturn(Option.of(exp));
            } else builder.buildReturn(Option.empty());
            currentBlockIsClosed = true;
            return null;
        }

        return visitChildren(ctx);
    }

    @Override // 表达式
    public Value visitExp(SysYParser.ExpContext ctx) {
        if (ctx.lVal() != null) {
            Value ptr = visit(ctx.lVal());
            return builder.buildLoad(ptr, Option.empty());
        }

        if (ctx.number() != null) return visit(ctx.number());

        if (ctx.IDENT() != null) {
            String name = ctx.IDENT().getText();
            Function function = (Function) symbolTable.resolve(name);

            List<Value> args = new ArrayList<>();
            if (ctx.funcRParams() != null) {
                args.add(visit(ctx.funcRParams().param().exp()));
                for (SysYParser.ExpContext argCtx : ctx.funcRParams().exp())
                    args.add(visit(argCtx));
            }
            Value[] argArray = args.toArray(new Value[0]);

            return builder.buildCall(function, argArray,
                    symbolTable.getFunctionReturnType(function) instanceof VoidType ?
                            Option.empty() : Option.of("call"));
        }

        if (ctx.exp().size() == 1) {
            if (ctx.unaryOp() != null) {
                Value operand = visit(ctx.exp(0));

                if (ctx.unaryOp().MINUS() != null) {
                    return builder.buildIntSub(zero, operand, WrapSemantics.Unspecified, Option.of("sub"));

                } else if (ctx.unaryOp().NOT() != null) {
                    Value cmp = builder.buildIntCompare(IntPredicate.Equal, operand, zero, Option.of("cmp"));
                    return builder.buildZeroExt(cmp, i32, Option.of("conv"));
                }

                return operand;
            }
            return visit(ctx.exp(0));
        }

        if (ctx.exp().size() == 2) {
            Value lhs = visit(ctx.exp(0));
            Value rhs = visit(ctx.exp(1));

            if (ctx.MUL() != null)
                return builder.buildIntMul(lhs, rhs, WrapSemantics.Unspecified, Option.of("mul"));

            if (ctx.DIV() != null)
                return builder.buildSignedDiv(lhs, rhs, false, Option.of("div"));

            if (ctx.MOD() != null)
                return builder.buildSignedRem(lhs, rhs, Option.of("rem"));

            if (ctx.PLUS() != null)
                return builder.buildIntAdd(lhs, rhs, WrapSemantics.Unspecified, Option.of("add"));

            if (ctx.MINUS() != null)
                return builder.buildIntSub(lhs, rhs, WrapSemantics.Unspecified, Option.of("sub"));
        }

        return visitChildren(ctx);
    }

    @Override
    @SuppressWarnings("unchecked")
    public Value visitCond(SysYParser.CondContext ctx) {
        if (ctx.LT() != null || ctx.GT() != null || ctx.LE() != null || ctx.GE() != null
                || ctx.EQ() != null || ctx.NEQ() != null) {
            Value left = visit(ctx.cond(0));
            Value right = visit(ctx.cond(1));

            IntPredicate intPredicate;
            if (ctx.LT() != null) intPredicate = IntPredicate.SignedLessThan;
            else if (ctx.GT() != null) intPredicate = IntPredicate.SignedGreaterThan;
            else if (ctx.LE() != null) intPredicate = IntPredicate.SignedLessEqual;
            else if (ctx.GE() != null) intPredicate = IntPredicate.SignedGreaterEqual;
            else if (ctx.EQ() != null) intPredicate = IntPredicate.Equal;
            else intPredicate = IntPredicate.NotEqual;

            Value cmp = builder.buildIntCompare(intPredicate, left, right, Option.of("cmp"));
            return builder.buildZeroExt(cmp, i32, Option.of("conv"));
        }

        if (ctx.AND() != null) {
            Value left = visit(ctx.cond(0));
            Value leftCond = builder.buildIntCompare(IntPredicate.NotEqual, left, zero, Option.of("cmp"));

            BasicBlock leftBlock = builder.getInsertionBlock().unwrap();
            BasicBlock rightBlock = context.newBasicBlock("and.rhs");
            BasicBlock endBlock = context.newBasicBlock("and.end");

            builder.buildConditionalBranch(leftCond, rightBlock, endBlock);

            currentFunction.addBasicBlock(rightBlock);
            builder.positionAfter(rightBlock);
            currentBlockIsClosed = false;
            Value right = visit(ctx.cond(1));
            Value rightCond = builder.buildIntCompare(IntPredicate.NotEqual, right, zero, Option.of("cmp"));
            Value rightBool = builder.buildZeroExt(rightCond, i32, Option.of("conv"));
            builder.buildBranch(endBlock);

            BasicBlock rightEndBlock = builder.getInsertionBlock().unwrap();

            currentFunction.addBasicBlock(endBlock);
            builder.positionAfter(endBlock);
            currentBlockIsClosed = false;

            PhiInstruction phiInstruction = builder.buildPhi(i32, Option.of("and.phi"));
            phiInstruction.addIncoming(new Pair<>(leftBlock, zero), new Pair<>(rightEndBlock, rightBool));

            return phiInstruction;
        }

        if (ctx.OR() != null) {
            Value left = visit(ctx.cond(0));
            Value leftCond = builder.buildIntCompare(IntPredicate.NotEqual, left, zero, Option.of("cmp"));

            BasicBlock leftBlock = builder.getInsertionBlock().unwrap();
            BasicBlock rightBlock = context.newBasicBlock("or.rhs");
            BasicBlock endBlock = context.newBasicBlock("or.end");

            builder.buildConditionalBranch(leftCond, endBlock, rightBlock);

            currentFunction.addBasicBlock(rightBlock);
            builder.positionAfter(rightBlock);
            currentBlockIsClosed = false;
            Value right = visit(ctx.cond(1));
            Value rightCond = builder.buildIntCompare(IntPredicate.NotEqual, right, zero, Option.of("cmp"));
            Value rightBool = builder.buildZeroExt(rightCond, i32, Option.of("conv"));
            builder.buildBranch(endBlock);

            BasicBlock rightEndBlock = builder.getInsertionBlock().unwrap();

            currentFunction.addBasicBlock(endBlock);
            builder.positionAfter(endBlock);
            currentBlockIsClosed = false;

            PhiInstruction phiInstruction = builder.buildPhi(i32, Option.of("or.phi"));
            phiInstruction.addIncoming(
                    new Pair<>(leftBlock, i32.getConstant(1, false)),
                    new Pair<>(rightEndBlock, rightBool));

            return phiInstruction;
        }

        return visit(ctx.exp());
    }

    @Override // 左值表达式
    public Value visitLVal(SysYParser.LValContext ctx) {
        String name = ctx.IDENT().getText();
        return symbolTable.resolve(name);
    }

    @Override // 数值
    public Value visitNumber(SysYParser.NumberContext ctx) {
        String integerText = ctx.INTEGER_CONST().getText();
        int integer = convertToDecimal(integerText);
        return i32.getConstant(integer, false);
    }

    private static int convertToDecimal(String literal) {
        if (literal.startsWith("0x") || literal.startsWith("0X")) {
            long val = Long.parseUnsignedLong(literal.substring(2), 16);
            return Math.toIntExact(val);
        } else if (literal.startsWith("0") && literal.length() > 1) {
            long val = Long.parseLong(literal, 8);
            return Math.toIntExact(val);
        } else {
            long val = Long.parseLong(literal);
            return Math.toIntExact(val);
        }
    }

    private int evaluateConstantExp(SysYParser.ExpContext ctx) {
        if (ctx.L_PAREN() != null) {
            return evaluateConstantExp(ctx.exp(0));
        }

        if (ctx.number() != null)
            return convertToDecimal(ctx.number().INTEGER_CONST().getText());

        if (ctx.exp().size() == 2) {
            int lhs = evaluateConstantExp(ctx.exp(0));
            int rhs = evaluateConstantExp(ctx.exp(1));
            if (ctx.PLUS() != null)  return lhs + rhs;
            if (ctx.MINUS() != null) return lhs - rhs;
            if (ctx.MUL() != null)   return lhs * rhs;
            if (ctx.DIV() != null)   return lhs / rhs;
            if (ctx.MOD() != null)   return lhs % rhs;
        }

        if (ctx.exp().size() == 1 && ctx.unaryOp() != null) {
            int val = evaluateConstantExp(ctx.exp(0));
            if (ctx.unaryOp().MINUS() != null) return -val;
            if (ctx.unaryOp().NOT() != null)   return val == 0 ? 1 : 0;
        }

        return 0;
    }

    static class SymbolTable {
        private final Map<String, Value> globalSymbols = new HashMap<>();
        private final Deque<Map<String, Value>> scopeStack = new ArrayDeque<>();
        private final Map<Function, Type> functionReturnTypes = new HashMap<>();

        public void enterScope() {
            scopeStack.push(new HashMap<>());
        }

        public void exitScope() {
            scopeStack.pop();
        }

        public void define(String name, Value value) {
            if (scopeStack.isEmpty()) {
                globalSymbols.put(name, value);
            } else {
                scopeStack.peek().put(name, value);
            }
        }

        public Value resolve(String name) {
            for (Map<String, Value> scope : scopeStack) {
                Value value = scope.get(name);
                if (value != null) return value;
            }
            return globalSymbols.get(name);
        }

        public void defineFunction(Function function, Type returnType) {
            functionReturnTypes.put(function, returnType);
        }

        public Type getFunctionReturnType(Function function) {
            return functionReturnTypes.get(function);
        }
    }

    static class LoopContext {
        BasicBlock condBlock;
        BasicBlock nextBlock;

        LoopContext(BasicBlock condBlock, BasicBlock nextBlock) {
            this.condBlock = condBlock;
            this.nextBlock = nextBlock;
        }
    }
}
