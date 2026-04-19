import java.util.List;

public abstract class Type {
    public abstract boolean equals(Type other);
}

class VoidType extends Type {
    private static final VoidType instance = new VoidType();
    private VoidType() {}
    public static VoidType get() { return instance; }

    @Override
    public boolean equals(Type other) {
        return other instanceof VoidType;
    }
}

class IntType extends Type {
    private static final IntType instance = new IntType();
    private IntType() {}
    public static IntType get() { return instance; }

    @Override
    public boolean equals(Type other) {
        return other instanceof IntType;
    }
}

class ArrayType extends Type {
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

class FunctionType extends Type {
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
