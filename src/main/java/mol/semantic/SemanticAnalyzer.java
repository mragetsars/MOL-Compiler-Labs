package mol.semantic;

import mol.visitor.Visitor;

import mol.ast.core.Program;
import mol.ast.core.Node;
import mol.ast.declarations.*;
import mol.ast.declarations.Module;
import mol.ast.expressions.*;
import mol.ast.expressions.literals.*;
import mol.ast.expressions.operators.BinaryOperator;
import mol.ast.expressions.operators.UnaryOperator;
import mol.ast.statements.*;
import mol.ast.types.*;

import java.util.*;

/**
 * Full semantic pass for the third compiler-design assignment.
 *
 * The analyzer deliberately keeps the public API compact: build it with a Program,
 * call analyze(), then printDiagnostics().  Internally it performs several passes:
 *  1) collect top-level declarations and member signatures;
 *  2) compute field-initialization summaries for methods;
 *  3) run name/type/definite-initialization checks;
 *  4) perform the bonus reachability pruning from main and emit warnings.
 */
public class SemanticAnalyzer extends Visitor<Void> {
    private static final TypeInfo ERROR_TYPE = TypeInfo.error();
    private static final TypeInfo VOID_TYPE = TypeInfo.primitive("void");
    private static final TypeInfo BOOL_TYPE = TypeInfo.primitive("bool");
    private static final TypeInfo INT_TYPE = TypeInfo.primitive("int");
    private static final TypeInfo FLOAT_TYPE = TypeInfo.primitive("float");
    private static final TypeInfo DOUBLE_TYPE = TypeInfo.primitive("double");
    private static final TypeInfo CHAR_TYPE = TypeInfo.primitive("char");

    private final Program program;
    private final LinkedHashMap<String, TypeDef> types = new LinkedHashMap<>();
    private final ArrayList<Diagnostic> diagnostics = new ArrayList<>();
    private final LinkedHashSet<String> diagnosticKeys = new LinkedHashSet<>();
    private int diagnosticSeq = 0;

    private TypeDef currentOwner;
    private MethodSymbol currentMethod;
    private Deque<Scope> scopes = new ArrayDeque<>();
    private AnalysisState state;
    private boolean summaryMode = false;
    private MethodSummary previousSummarySnapshot;
    private Set<String> reachableTypeNames = new LinkedHashSet<>();

    public SemanticAnalyzer(Program program) {
        this.program = program;
    }

    public static List<String> analyzeAndGetMessages(Program program) {
        SemanticAnalyzer analyzer = new SemanticAnalyzer(program);
        analyzer.analyze();
        return analyzer.getDiagnosticMessages();
    }

    public void analyze() {
        collectTopLevelDeclarations();
        collectMembersAndValidateTypes();
        computeMethodSummaries();
        runFullSemanticCheck();
        runReachabilityOptimization();
    }

    public List<String> getDiagnosticMessages() {
        diagnostics.sort(Comparator
                .comparingInt((Diagnostic d) -> d.line)
                .thenComparingInt(d -> d.seq));
        ArrayList<String> messages = new ArrayList<>();
        for (Diagnostic d : diagnostics) {
            messages.add(d.message);
        }
        return messages;
    }

    public void printDiagnostics() {
        for (String message : getDiagnosticMessages()) {
            System.out.println(message);
        }
    }

    public boolean hasErrors() {
        for (Diagnostic diagnostic : diagnostics) {
            if (!diagnostic.warning) {
                return true;
            }
        }
        return false;
    }

    // ---------------------------------------------------------------------
    // Pass 1: declarations
    // ---------------------------------------------------------------------

    private void collectTopLevelDeclarations() {
        for (TopLevelDecl decl : program.getTopLevelDeclarations()) {
            if (decl instanceof ModuleDecl) {
                Module module = ((ModuleDecl) decl).getModule();
                String name = module.getName().getName();
                if (types.containsKey(name)) {
                    addError(module.getLine(), name + " already defined");
                    continue;
                }
                types.put(name, new TypeDef(name, TypeKind.MODULE, module, null));
            } else if (decl instanceof StructDecl) {
                Struct struct = ((StructDecl) decl).getStruct();
                String name = struct.getName().getName();
                if (types.containsKey(name)) {
                    addError(struct.getLine(), name + " already defined");
                    continue;
                }
                types.put(name, new TypeDef(name, TypeKind.STRUCT, null, struct));
            }
        }
    }

    private void collectMembersAndValidateTypes() {
        for (TypeDef typeDef : types.values()) {
            collectTypeMembers(typeDef);
        }
        for (TypeDef typeDef : types.values()) {
            validateTypeDef(typeDef);
        }
    }

    private void collectTypeMembers(TypeDef owner) {
        for (Member member : owner.getMembers()) {
            if (member instanceof VarDecl) {
                Var var = ((VarDecl) member).getVar();
                String name = var.getName().getName();
                if (owner.fields.containsKey(name) || owner.methods.containsKey(name)) {
                    addError(var.getLine(), name + " already defined");
                    continue;
                }
                TypeInfo type = declaredTypeOfVar(var);
                FieldSymbol field = new FieldSymbol(name, type, var.getIsMutable(), isPrivate(member), var.getLine(), owner, var);
                owner.fields.put(name, field);
                owner.memberOrder.add(field.key());
            } else if (member instanceof MethodDecl) {
                Method method = ((MethodDecl) member).getMethod();
                String name = method.getName().getName();
                if (owner.fields.containsKey(name)) {
                    addError(method.getLine(), name + " already defined");
                    continue;
                }
                MethodSymbol symbol = new MethodSymbol(name, typeOf(method.getReturnType()), isPrivate(member), method.getLine(), owner, method);
                for (Parameter parameter : method.getParameters()) {
                    symbol.parameters.add(new VarSymbol(parameter.getName().getName(), typeOf(parameter.getType()), parameter.getIsMutable(), true, parameter.getLine(), false, null));
                }
                ArrayList<MethodSymbol> overloads = owner.methods.computeIfAbsent(name, k -> new ArrayList<>());
                boolean duplicate = false;
                for (MethodSymbol old : overloads) {
                    if (old.sameSignature(symbol)) {
                        duplicate = true;
                        break;
                    }
                }
                if (duplicate) {
                    addError(method.getLine(), name + " already defined");
                    continue;
                }
                overloads.add(symbol);
            }
        }
    }

    private void validateTypeDef(TypeDef typeDef) {
        for (String includeName : typeDef.includes()) {
            if (!types.containsKey(includeName)) {
                addError(typeDef.line(), includeName + " not declared");
            }
        }
        for (FieldSymbol field : typeDef.fields.values()) {
            validateType(field.type, field.line);
            if (field.varAst.getConstructorCall() != null) {
                ConstructorCall constructorCall = field.varAst.getConstructorCall();
                validateConstructorCall(constructorCall);
            }
        }
        for (ArrayList<MethodSymbol> overloads : typeDef.methods.values()) {
            for (MethodSymbol method : overloads) {
                validateType(method.returnType, method.line);
                for (VarSymbol parameter : method.parameters) {
                    validateType(parameter.type, parameter.line);
                }
            }
        }
    }

    private boolean isPrivate(Member member) {
        return member.getAccessModifier() == AccessModifier.PRIVATE;
    }

    private TypeInfo declaredTypeOfVar(Var var) {
        if (var.getType() != null) {
            return typeOf(var.getType());
        }
        if (var.getConstructorCall() != null) {
            return TypeInfo.user(var.getConstructorCall().getName().getName());
        }
        return ERROR_TYPE;
    }

    private TypeInfo typeOf(Type type) {
        if (type == null) {
            return ERROR_TYPE;
        }
        if (type instanceof PrimitiveType) {
            return TypeInfo.primitive(((PrimitiveType) type).getPrimitive().toString().toLowerCase());
        }
        if (type instanceof UserDefinedType) {
            return TypeInfo.user(((UserDefinedType) type).getId().getName());
        }
        return ERROR_TYPE;
    }

    private void validateType(TypeInfo type, int line) {
        if (type == null || type.isError || type.isPrimitive()) {
            return;
        }
        if (!types.containsKey(type.name)) {
            addError(line, type.name + " not declared");
        }
    }

    private boolean isAssignable(TypeInfo source, TypeInfo target) {
        return conversionCost(source, target) != Integer.MAX_VALUE;
    }

    private int conversionCost(TypeInfo source, TypeInfo target) {
        if (source == null || target == null || source.isError || target.isError) {
            return 0;
        }
        if (source.equals(target)) {
            return 0;
        }
        if (source.equals(CHAR_TYPE) && target.equals(INT_TYPE)) {
            return 1;
        }
        if ((source.equals(INT_TYPE) || source.equals(CHAR_TYPE)) && target.equals(FLOAT_TYPE)) {
            return source.equals(INT_TYPE) ? 1 : 2;
        }
        if ((source.equals(INT_TYPE) || source.equals(CHAR_TYPE)) && target.equals(DOUBLE_TYPE)) {
            return source.equals(INT_TYPE) ? 2 : 3;
        }
        if (source.equals(FLOAT_TYPE) && target.equals(DOUBLE_TYPE)) {
            return 1;
        }
        if (!source.isPrimitive() && !target.isPrimitive()) {
            return referenceConversionDistance(source.name, target.name);
        }
        return Integer.MAX_VALUE;
    }

    private int referenceConversionDistance(String sourceName, String targetName) {
        if (Objects.equals(sourceName, targetName)) {
            return 0;
        }
        int distance = 0;
        String current = sourceName;
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        while (current != null && seen.add(current)) {
            TypeDef typeDef = types.get(current);
            if (typeDef == null || typeDef.includes().isEmpty()) {
                break;
            }
            current = typeDef.includes().get(0);
            distance++;
            if (Objects.equals(current, targetName)) {
                return distance;
            }
        }
        return Integer.MAX_VALUE;
    }

    private void validateConstructorCall(ConstructorCall constructorCall) {
        if (constructorCall == null) {
            return;
        }
        String typeName = constructorCall.getName().getName();
        if (!types.containsKey(typeName)) {
            addError(constructorCall.getLine(), typeName + " not declared");
        }
    }

    private ConstructorCall constructorAlternative(MethodCall methodCall) {
        if (methodCall == null || methodCall.getInstance() != null || methodCall.getCallee() == null) {
            return null;
        }
        String name = methodCall.getCallee().getName();
        if (!types.containsKey(name)) {
            return null;
        }
        ConstructorCall constructor = new ConstructorCall(new Identifier(name));
        constructor.setLine(methodCall.getLine());
        for (Expression argument : methodCall.getArguments()) {
            constructor.addArgument(argument);
        }
        return constructor;
    }

    private TypeInfo evaluateConstructorExpression(ConstructorCall constructorCall) {
        validateConstructorCall(constructorCall);
        String typeName = constructorCall.getName().getName();
        TypeDef typeDef = types.get(typeName);
        ArrayList<TypeInfo> argumentTypes = new ArrayList<>();
        for (Expression argument : constructorCall.getArguments()) {
            argumentTypes.add(evalExpression(argument, ReadContext.VALUE));
        }
        if (typeDef == null) {
            return ERROR_TYPE;
        }
        List<FieldSymbol> fields = allFields(typeDef);
        if (!argumentTypes.isEmpty() && argumentTypes.size() != fields.size()) {
            addError(constructorCall.getLine(), "Constructor argument count mismatch for " + typeName
                    + ". Expected 0 or " + fields.size() + ", got " + argumentTypes.size());
            return TypeInfo.user(typeName);
        }
        if (argumentTypes.size() == fields.size()) {
            for (int i = 0; i < fields.size(); i++) {
                TypeInfo actual = argumentTypes.get(i);
                TypeInfo expected = fields.get(i).type;
                if (!actual.isError && !isAssignable(actual, expected)) {
                    addError(constructorCall.getLine(), "Constructor argument " + (i + 1)
                            + " of " + typeName + " has type " + actual + ", expected " + expected);
                }
            }
        }
        return TypeInfo.user(typeName);
    }

    private Map<String, Boolean> constructorFieldState(ConstructorCall constructorCall) {
        TypeDef typeDef = types.get(constructorCall.getName().getName());
        if (typeDef == null) {
            return null;
        }
        LinkedHashMap<String, Boolean> result = new LinkedHashMap<>(freshFieldMap(typeDef, false));
        List<FieldSymbol> fields = allFields(typeDef);
        if (constructorCall.getArguments().size() == fields.size()) {
            for (int i = 0; i < fields.size(); i++) {
                result.put(fields.get(i).key(), true);
                TypeInfo argumentType = typeOfExpressionWithoutDiagnostics(constructorCall.getArguments().get(i));
                Map<String, Boolean> nested = objectFieldStateOfExpression(
                        constructorCall.getArguments().get(i), argumentType);
                if (nested != null) {
                    result.putAll(nested);
                }
            }
        }
        return result;
    }

    // ---------------------------------------------------------------------
    // Pass 2: method summaries for field definite-assignment effects
    // ---------------------------------------------------------------------

    private void computeMethodSummaries() {
        for (MethodSymbol method : allMethods()) {
            method.summary = new MethodSummary();
        }

        boolean changed = true;
        int iterations = 0;
        while (changed && iterations < 32) {
            iterations++;
            changed = false;
            HashMap<MethodSymbol, MethodSummary> oldSummaries = new HashMap<>();
            for (MethodSymbol method : allMethods()) {
                oldSummaries.put(method, method.summary.copy());
            }
            for (MethodSymbol method : allMethods()) {
                MethodSummary newSummary = computeSummary(method, oldSummaries);
                if (!newSummary.equals(method.summary)) {
                    method.summary = newSummary;
                    changed = true;
                }
            }
        }
    }

    private MethodSummary computeSummary(MethodSymbol method, Map<MethodSymbol, MethodSummary> previous) {
        boolean oldMode = summaryMode;
        TypeDef oldOwner = currentOwner;
        MethodSymbol oldMethod = currentMethod;
        Deque<Scope> oldScopes = scopes;
        AnalysisState oldState = state;

        summaryMode = true;
        currentOwner = method.owner;
        currentMethod = method;
        previousSummarySnapshot = null;
        scopes = new ArrayDeque<>();
        state = AnalysisState.forMethod(method, false);
        initializeDeclaredFieldState(currentOwner);
        pushScope();
        for (VarSymbol parameter : method.parameters) {
            declareParameterForAnalysis(parameter);
        }
        SummaryFrame frame = new SummaryFrame(previous);
        state.summaryFrame = frame;
        analyzeStatement(method.methodAst.getBody());

        MethodSummary result = new MethodSummary();
        result.readBeforeInit.addAll(frame.readBeforeInit);
        result.assignedOnExit.addAll(state.thisInitializedFields);

        popScope();
        state = oldState;
        scopes = oldScopes;
        currentMethod = oldMethod;
        currentOwner = oldOwner;
        summaryMode = oldMode;
        previousSummarySnapshot = null;
        return result;
    }

    // ---------------------------------------------------------------------
    // Pass 3: semantic check
    // ---------------------------------------------------------------------

    private void runFullSemanticCheck() {
        for (TypeDef typeDef : types.values()) {
            currentOwner = typeDef;
            for (Member member : typeDef.getMembers()) {
                if (member instanceof MethodDecl) {
                    Method method = ((MethodDecl) member).getMethod();
                    MethodSymbol symbol = findExactMethodSymbol(typeDef, method);
                    if (symbol != null) {
                        analyzeMethod(symbol);
                    }
                }
            }
        }
        currentOwner = null;
        currentMethod = null;
    }

    private void analyzeMethod(MethodSymbol method) {
        TypeDef oldOwner = currentOwner;
        MethodSymbol oldMethod = currentMethod;
        Deque<Scope> oldScopes = scopes;
        AnalysisState oldState = state;
        boolean oldMode = summaryMode;

        summaryMode = false;
        currentOwner = method.owner;
        currentMethod = method;
        scopes = new ArrayDeque<>();
        state = AnalysisState.forMethod(method, method.name.equals("main"));
        initializeDeclaredFieldState(currentOwner);

        pushScope();
        for (VarSymbol parameter : method.parameters) {
            declareParameter(parameter);
        }
        analyzeStatement(method.methodAst.getBody());
        popScope();

        state = oldState;
        scopes = oldScopes;
        currentMethod = oldMethod;
        currentOwner = oldOwner;
        summaryMode = oldMode;
    }

    private MethodSymbol findExactMethodSymbol(TypeDef owner, Method method) {
        ArrayList<MethodSymbol> overloads = owner.methods.get(method.getName().getName());
        if (overloads == null) {
            return null;
        }
        ArrayList<TypeInfo> paramTypes = new ArrayList<>();
        for (Parameter parameter : method.getParameters()) {
            paramTypes.add(typeOf(parameter.getType()));
        }
        TypeInfo ret = typeOf(method.getReturnType());
        for (MethodSymbol symbol : overloads) {
            if (symbol.returnType.equals(ret) && symbol.parameterTypes().equals(paramTypes)) {
                return symbol;
            }
        }
        return overloads.isEmpty() ? null : overloads.get(0);
    }

    private void pushScope() {
        scopes.push(new Scope());
    }

    private void popScope() {
        scopes.pop();
    }

    private void declareParameter(VarSymbol parameter) {
        if (scopes.peek().locals.containsKey(parameter.name)) {
            addError(parameter.line, parameter.name + " already defined");
            return;
        }
        VarSymbol copy = parameter.copy();
        copy.initialized = true;
        scopes.peek().locals.put(copy.name, copy);
        initializeObjectFieldsForVariable(copy, true);
    }

    private void declareParameterForAnalysis(VarSymbol parameter) {
        VarSymbol copy = parameter.copy();
        copy.initialized = true;
        scopes.peek().locals.putIfAbsent(copy.name, copy);
        initializeObjectFieldsForVariable(copy, true);
    }

    private void declareLocal(Var var, Expression initial) {
        TypeInfo type = declaredTypeOfVar(var);
        validateType(type, var.getLine());
        String name = var.getName().getName();
        Scope current = scopes.peek();
        if (current.locals.containsKey(name)) {
            if (!summaryMode) {
                addError(var.getLine(), name + " already defined");
            }
            return;
        }

        boolean initialized = false;
        TypeInfo initializerType = null;
        if (var.getConstructorCall() != null) {
            initialized = true;
            initializerType = evaluateConstructorForVariable(var.getConstructorCall(), name, type);
        } else if (initial != null) {
            initializerType = evalExpression(initial, ReadContext.VALUE);
            if (!type.isError && !initializerType.isError && !isAssignable(initializerType, type)) {
                addError(initial.getLine(), "Type mismatch in assignment. Cannot assign "
                        + initializerType + " to " + type);
            }
            initialized = true;
        } else if (!type.isPrimitive()) {
            initialized = true;
        }

        VarSymbol symbol = new VarSymbol(name, type, var.getIsMutable(), initialized,
                var.getLine(), false, null);
        current.locals.put(name, symbol);
        if (!type.isPrimitive()) {
            state.objectInitializedFields.putIfAbsent(name,
                    freshFieldMap(types.get(type.name), false));
            if (initial != null && initializerType != null) {
                markObjectFieldsAfterObjectAssignment(name, type, initial, initializerType);
            }
        }
    }

    private TypeInfo evaluateConstructorForVariable(
            ConstructorCall constructorCall, String variableName, TypeInfo targetType) {
        if (constructorCall == null) {
            return ERROR_TYPE;
        }
        TypeInfo sourceType = evaluateConstructorExpression(constructorCall);
        if (!targetType.isError && !sourceType.isError && !isAssignable(sourceType, targetType)) {
            addError(constructorCall.getLine(), "Type mismatch in assignment. Cannot assign "
                    + sourceType + " to " + targetType);
        }
        Map<String, Boolean> objectState = constructorFieldState(constructorCall);
        if (objectState != null) {
            state.objectInitializedFields.put(variableName, objectState);
        }
        return sourceType;
    }

    private void initializeDeclaredFieldState(TypeDef owner) {
        if (state == null || owner == null) {
            return;
        }
        for (FieldSymbol field : allFields(owner)) {
            ConstructorCall constructorCall = field.varAst.getConstructorCall();
            if (constructorCall == null) {
                continue;
            }
            state.thisInitializedFields.add(field.key());
            Map<String, Boolean> nested = constructorFieldState(constructorCall);
            if (nested != null) {
                for (Map.Entry<String, Boolean> entry : nested.entrySet()) {
                    if (Boolean.TRUE.equals(entry.getValue())) {
                        state.thisInitializedFields.add(entry.getKey());
                    }
                }
            }
        }
    }

    private void initializeObjectFieldsForVariable(VarSymbol variable, boolean allInitialized) {
        if (state == null || variable.type == null || variable.type.isPrimitive() || variable.type.isError) {
            return;
        }
        TypeDef typeDef = types.get(variable.type.name);
        if (typeDef == null) {
            return;
        }
        state.objectInitializedFields.put(variable.name, freshFieldMap(typeDef, allInitialized));
    }

    private Map<String, Boolean> freshFieldMap(TypeDef typeDef, boolean init) {
        LinkedHashMap<String, Boolean> result = new LinkedHashMap<>();
        if (typeDef == null) {
            return result;
        }
        for (FieldSymbol field : allFields(typeDef)) {
            result.put(field.key(), init);
        }
        return result;
    }

    private void analyzeStatement(Statement statement) {
        if (statement == null) {
            return;
        }
        if (statement instanceof Block) {
            visitBlock((Block) statement);
        } else if (statement instanceof VarDeclStmt) {
            VarDeclStmt varDeclStmt = (VarDeclStmt) statement;
            declareLocal(varDeclStmt.getVar(), varDeclStmt.getInitial());
        } else if (statement instanceof AssignStmt) {
            analyzeAssignment((AssignStmt) statement);
        } else if (statement instanceof MethodCallStmt) {
            evalMethodCall(((MethodCallStmt) statement).getMethodCall(), ReadContext.VALUE);
        } else if (statement instanceof ReturnStmt) {
            analyzeReturn((ReturnStmt) statement);
        } else if (statement instanceof IfStmt) {
            analyzeIf((IfStmt) statement);
        } else if (statement instanceof ForStmt) {
            analyzeFor((ForStmt) statement);
        } else if (statement instanceof WhileStmt) {
            analyzeWhile((WhileStmt) statement);
        } else if (statement instanceof InputStmt) {
            analyzeInput((InputStmt) statement);
        } else if (statement instanceof OutputStmt) {
            evalExpression(((OutputStmt) statement).getValue(), ReadContext.VALUE);
        }
    }

    private void visitBlock(Block block) {
        pushScope();
        for (Statement statement : block.getStatements()) {
            analyzeStatement(statement);
        }
        popScope();
    }

    private void analyzeAssignment(AssignStmt stmt) {
        TypeInfo source = evalExpression(stmt.getRight(), ReadContext.VALUE);
        LocationTarget target = resolveLocationForAssignment(stmt.getLeft());
        boolean typeMismatch = false;
        if (target.type != null && !target.type.isError && !source.isError && !isAssignable(source, target.type)) {
            addError(stmt.getLine(), "Type mismatch in assignment. Cannot assign " + source + " to " + target.type);
            typeMismatch = true;
        }
        if (target.local != null) {
            if (!typeMismatch && !target.local.mutable) {
                addError(stmt.getLine(), "Cannot modify immutable variable " + target.local.name);
            }
            target.local.initialized = true;
            if (!target.local.type.isPrimitive()) {
                markObjectFieldsAfterObjectAssignment(target.local.name, target.local.type, stmt.getRight(), source);
            }
        }
        if (target.field != null) {
            if (!typeMismatch && !target.field.mutable && isFieldInitialized(target)) {
                addError(stmt.getLine(), "Cannot modify immutable field " + target.field.name);
            }
            markFieldInitialized(target);
        }
    }

    private void markObjectFieldsAfterObjectAssignment(String varName, TypeInfo targetType, Expression sourceExpr, TypeInfo sourceType) {
        TypeDef typeDef = types.get(targetType.name);
        if (typeDef == null) {
            return;
        }
        Map<String, Boolean> objectState = state.objectInitializedFields.computeIfAbsent(varName, k -> freshFieldMap(typeDef, false));
        if (sourceType.isError || !isAssignable(sourceType, targetType)) {
            return;
        }

        Map<String, Boolean> sourceState = objectFieldStateOfExpression(sourceExpr, sourceType);
        if (sourceState != null) {
            LinkedHashMap<String, Boolean> merged = new LinkedHashMap<>();
            for (String key : objectState.keySet()) {
                merged.put(key, sourceState.getOrDefault(key, false));
            }
            for (Map.Entry<String, Boolean> entry : sourceState.entrySet()) {
                merged.putIfAbsent(entry.getKey(), entry.getValue());
            }
            state.objectInitializedFields.put(varName, merged);
            return;
        }

        // A method/constructor result of the same object type is treated as a
        // fully initialized value because the available AST does not expose a
        // concrete local-object field state for that expression.
        for (String key : objectState.keySet()) {
            objectState.put(key, true);
        }
    }

    private Map<String, Boolean> objectFieldStateOfExpression(Expression expr, TypeInfo sourceType) {
        if (expr == null || sourceType == null || sourceType.isPrimitive() || sourceType.isError || state == null) {
            return null;
        }
        if (expr instanceof ParanthesisExpr) {
            return objectFieldStateOfExpression(((ParanthesisExpr) expr).getExpression(), sourceType);
        }
        if (expr instanceof ConstructorCall) {
            return constructorFieldState((ConstructorCall) expr);
        }
        if (expr instanceof MethodCall) {
            ConstructorCall constructor = constructorAlternative((MethodCall) expr);
            if (constructor != null) {
                return constructorFieldState(constructor);
            }
        }
        if (expr instanceof SimpleLoc) {
            VarSymbol sourceLocal = resolveLocal(((SimpleLoc) expr).getId().getName());
            if (sourceLocal != null && sourceType.equals(sourceLocal.type)) {
                Map<String, Boolean> src = state.objectInitializedFields.get(sourceLocal.name);
                return src == null ? null : new LinkedHashMap<>(src);
            }
        }
        if (expr instanceof ThisLoc && currentOwner != null && sourceType.equals(TypeInfo.user(currentOwner.name))) {
            TypeDef typeDef = types.get(sourceType.name);
            LinkedHashMap<String, Boolean> src = new LinkedHashMap<>();
            if (typeDef != null) {
                for (FieldSymbol field : allFields(typeDef)) {
                    src.put(field.key(), state.thisInitializedFields.contains(field.key()));
                }
            }
            return src;
        }
        return null;
    }

    private void analyzeReturn(ReturnStmt stmt) {
        TypeInfo actual = stmt.getValue() == null ? VOID_TYPE : evalExpression(stmt.getValue(), ReadContext.VALUE);
        TypeInfo expected = currentMethod == null ? VOID_TYPE : currentMethod.returnType;
        if (!expected.isError && !actual.isError && !isAssignable(actual, expected)) {
            addError(stmt.getLine(), "Return type mismatch. Expected " + expected + ", got " + actual);
        }
    }

    private void analyzeIf(IfStmt stmt) {
        TypeInfo cond = evalExpression(stmt.getCondition(), ReadContext.VALUE);
        if (!cond.isError && !cond.equals(BOOL_TYPE)) {
            addError(stmt.getLine(), "Condition type must be bool");
        }
        AnalysisState before = state.copy();
        IdentityHashMap<VarSymbol, Boolean> localsBefore = snapshotLocalInitialization();
        analyzeStatement(stmt.getThenBranch());
        AnalysisState thenState = state.copy();
        IdentityHashMap<VarSymbol, Boolean> localsThen = snapshotLocalInitialization();
        state = before.copy();
        restoreLocalInitialization(localsBefore);
        if (stmt.getElseBranch() != null) {
            analyzeStatement(stmt.getElseBranch());
        }
        AnalysisState elseState = state.copy();
        IdentityHashMap<VarSymbol, Boolean> localsElse = snapshotLocalInitialization();
        state = AnalysisState.mergeAfterIf(before, thenState, elseState, stmt.getElseBranch() != null);
        mergeLocalInitialization(localsBefore, localsThen, localsElse, stmt.getElseBranch() != null);
    }

    private void analyzeWhile(WhileStmt stmt) {
        TypeInfo cond = evalExpression(stmt.getCondition(), ReadContext.VALUE);
        if (!cond.isError && !cond.equals(BOOL_TYPE)) {
            addError(stmt.getLine(), "Condition type must be bool");
        }
        AnalysisState before = state.copy();
        IdentityHashMap<VarSymbol, Boolean> localsBefore = snapshotLocalInitialization();
        analyzeStatement(stmt.getBody());
        state = before;
        restoreLocalInitialization(localsBefore);
    }

    private void analyzeFor(ForStmt stmt) {
        pushScope();
        for (Statement initializer : stmt.getInitializers()) {
            analyzeStatement(initializer);
        }
        if (stmt.getCondition() != null) {
            TypeInfo cond = evalExpression(stmt.getCondition(), ReadContext.VALUE);
            if (!cond.isError && !cond.equals(BOOL_TYPE)) {
                addError(stmt.getLine(), "Condition type must be bool");
            }
        }
        AnalysisState beforeBody = state.copy();
        IdentityHashMap<VarSymbol, Boolean> localsBeforeBody = snapshotLocalInitialization();
        analyzeStatement(stmt.getBody());
        for (AssignStmt updater : stmt.getUpdaters()) {
            analyzeAssignment(updater);
        }
        state = beforeBody;
        restoreLocalInitialization(localsBeforeBody);
        popScope();
    }

    private void analyzeInput(InputStmt stmt) {
        LocationTarget target = resolveLocationForAssignment(stmt.getLoc());
        if (target.local != null) {
            if (!target.local.mutable) {
                addError(stmt.getLine(), "Cannot modify immutable variable " + target.local.name);
            }
            target.local.initialized = true;
        }
        if (target.field != null) {
            if (!target.field.mutable && isFieldInitialized(target)) {
                addError(stmt.getLine(), "Cannot modify immutable field " + target.field.name);
            }
            markFieldInitialized(target);
        }
    }

    private TypeInfo evalExpression(Expression expr, ReadContext context) {
        if (expr == null) {
            return VOID_TYPE;
        }
        if (expr instanceof ConstantExpression) {
            return typeOfConstant(((ConstantExpression) expr).getValue());
        }
        if (expr instanceof IntLiteral) {
            return INT_TYPE;
        }
        if (expr instanceof FloatLiteral) {
            return FLOAT_TYPE;
        }
        if (expr instanceof DoubleLiteral) {
            return DOUBLE_TYPE;
        }
        if (expr instanceof CharLiteral) {
            return CHAR_TYPE;
        }
        if (expr instanceof BoolLiteral) {
            return BOOL_TYPE;
        }
        if (expr instanceof Location) {
            return resolveLocationForRead((Location) expr).type;
        }
        if (expr instanceof MethodCall) {
            ConstructorCall constructor = constructorAlternative((MethodCall) expr);
            if (constructor != null) {
                return evaluateConstructorExpression(constructor);
            }
            return evalMethodCall((MethodCall) expr, context);
        }
        if (expr instanceof ConstructorCall) {
            return evaluateConstructorExpression((ConstructorCall) expr);
        }
        if (expr instanceof ParanthesisExpr) {
            return evalExpression(((ParanthesisExpr) expr).getExpression(), context);
        }
        if (expr instanceof UnaryExpression) {
            UnaryExpression unary = (UnaryExpression) expr;
            TypeInfo operand = evalExpression(unary.getExpression(), ReadContext.VALUE);
            if (unary.getOperand() == UnaryOperator.NOT) {
                return BOOL_TYPE;
            }
            return operand;
        }
        if (expr instanceof UnaryOpExpr) {
            UnaryOpExpr unary = (UnaryOpExpr) expr;
            TypeInfo operand = evalExpression(unary.getOperand(), ReadContext.VALUE);
            if (unary.getOperator() == UnaryOpExpr.Operator.NOT) {
                return BOOL_TYPE;
            }
            return operand;
        }
        if (expr instanceof BinaryExpression) {
            return evalBinary((BinaryExpression) expr);
        }
        return ERROR_TYPE;
    }

    private TypeInfo typeOfConstant(Object value) {
        if (value instanceof Integer) {
            return INT_TYPE;
        }
        if (value instanceof Float) {
            return FLOAT_TYPE;
        }
        if (value instanceof Double) {
            return DOUBLE_TYPE;
        }
        if (value instanceof Character) {
            return CHAR_TYPE;
        }
        if (value instanceof Boolean) {
            return BOOL_TYPE;
        }
        return ERROR_TYPE;
    }

    private TypeInfo evalBinary(BinaryExpression expr) {
        TypeInfo left = evalExpression(expr.getLeftOperand(), ReadContext.VALUE);
        TypeInfo right = evalExpression(expr.getRightOperand(), ReadContext.VALUE);
        BinaryOperator op = expr.getOperator();
        if (op == BinaryOperator.LESS_THAN || op == BinaryOperator.GREATER_THAN ||
                op == BinaryOperator.LESS_THAN_OR_EQUAL_TO || op == BinaryOperator.GREATER_THAN_OR_EQUAL_TO ||
                op == BinaryOperator.EQUALITY || op == BinaryOperator.INEQUALITY ||
                op == BinaryOperator.AND || op == BinaryOperator.OR) {
            return BOOL_TYPE;
        }
        if (left.isError || right.isError) {
            return ERROR_TYPE;
        }
        if (left.equals(right)) {
            return left;
        }
        if (left.isNumeric() && right.isNumeric()) {
            if (left.equals(DOUBLE_TYPE) || right.equals(DOUBLE_TYPE)) {
                return DOUBLE_TYPE;
            }
            if (left.equals(FLOAT_TYPE) || right.equals(FLOAT_TYPE)) {
                return FLOAT_TYPE;
            }
            return INT_TYPE;
        }
        return left;
    }

    private TypeInfo evalMethodCall(MethodCall call, ReadContext context) {
        for (Expression argument : call.getArguments()) {
            evalExpression(argument, ReadContext.VALUE);
        }

        MethodResolution resolution = resolveMethodCall(call, true);
        if (resolution.method == null) {
            return ERROR_TYPE;
        }

        MethodSymbol method = resolution.method;
        checkCallFieldPreconditionsAndApplyEffects(call, resolution);
        return method.returnType;
    }

    private MethodResolution resolveMethodCall(MethodCall call, boolean emitDiagnostics) {
        String methodName = call.getCallee().getName();
        Receiver receiver = resolveReceiver(call.getInstance(), emitDiagnostics);
        TypeDef searchOwner = receiver.typeDef;
        ArrayList<MethodSymbol> candidates = new ArrayList<>();

        if (searchOwner != null) {
            candidates.addAll(lookupMethods(searchOwner, methodName, new LinkedHashSet<>()));
        } else if (receiver.kind == ReceiverKind.NONE) {
            if (currentOwner != null) {
                candidates.addAll(lookupMethods(currentOwner, methodName, new LinkedHashSet<>()));
            }
            if (candidates.isEmpty()) {
                candidates.addAll(lookupGlobalMethods(methodName));
            }
        }

        if (candidates.isEmpty()) {
            if (emitDiagnostics && !summaryMode) {
                addError(call.getLine(), methodName + " not declared");
            }
            return new MethodResolution(null, receiver);
        }

        ArrayList<TypeInfo> argTypes = new ArrayList<>();
        for (Expression argument : call.getArguments()) {
            argTypes.add(typeOfExpressionWithoutDiagnostics(argument));
        }

        MethodSymbol sameCount = null;
        MethodSymbol best = null;
        int bestCost = Integer.MAX_VALUE;
        boolean ambiguous = false;
        for (MethodSymbol candidate : candidates) {
            if (candidate.parameters.size() != argTypes.size()) {
                continue;
            }
            if (sameCount == null) {
                sameCount = candidate;
            }
            int cost = 0;
            boolean compatible = true;
            for (int i = 0; i < argTypes.size(); i++) {
                int itemCost = conversionCost(argTypes.get(i), candidate.parameters.get(i).type);
                if (itemCost == Integer.MAX_VALUE) {
                    compatible = false;
                    break;
                }
                cost += itemCost;
            }
            if (!compatible) {
                continue;
            }
            if (cost < bestCost) {
                best = candidate;
                bestCost = cost;
                ambiguous = false;
            } else if (cost == bestCost) {
                ambiguous = true;
            }
        }

        if (best != null && !ambiguous) {
            if (best.isPrivate && !isPrivateAccessAllowed(best.owner, receiver)) {
                if (emitDiagnostics && !summaryMode) {
                    addError(call.getLine(), best.name + " is private");
                }
            }
            return new MethodResolution(best, receiver);
        }
        if (best != null) {
            if (emitDiagnostics && !summaryMode) {
                addError(call.getLine(), "Ambiguous overload for method " + methodName);
            }
            return new MethodResolution(best, receiver);
        }

        MethodSymbol expectedSource = sameCount != null ? sameCount : candidates.get(0);
        if (sameCount == null) {
            if (emitDiagnostics && !summaryMode) {
                addError(call.getLine(), "Argument count mismatch for method " + methodName
                        + ". Expected " + expectedSource.parameters.size() + ", got " + argTypes.size());
            }
            return new MethodResolution(expectedSource, receiver);
        }
        for (int i = 0; i < argTypes.size(); i++) {
            TypeInfo expected = sameCount.parameters.get(i).type;
            TypeInfo actual = argTypes.get(i);
            if (!actual.isError && !isAssignable(actual, expected)) {
                if (emitDiagnostics && !summaryMode) {
                    addError(call.getLine(), "Argument type mismatch for method " + methodName
                            + ", parameter " + (i + 1) + ". Expected " + expected + ", got " + actual);
                }
                break;
            }
        }
        if (sameCount.isPrivate && !isPrivateAccessAllowed(sameCount.owner, receiver)) {
            if (emitDiagnostics && !summaryMode) {
                addError(call.getLine(), sameCount.name + " is private");
            }
        }
        return new MethodResolution(sameCount, receiver);
    }

    private TypeInfo typeOfExpressionWithoutDiagnostics(Expression expr) {
        int oldSize = diagnostics.size();
        LinkedHashSet<String> oldKeys = new LinkedHashSet<>(diagnosticKeys);
        AnalysisState savedState = state == null ? null : state.copy();
        LinkedHashSet<String> savedSummaryReads = null;
        if (state != null && state.summaryFrame != null) {
            savedSummaryReads = new LinkedHashSet<>(state.summaryFrame.readBeforeInit);
        }
        TypeInfo type = evalExpression(expr, ReadContext.TYPE_ONLY);
        while (diagnostics.size() > oldSize) {
            diagnostics.remove(diagnostics.size() - 1);
        }
        diagnosticKeys.clear();
        diagnosticKeys.addAll(oldKeys);
        state = savedState;
        if (state != null && state.summaryFrame != null && savedSummaryReads != null) {
            state.summaryFrame.readBeforeInit.clear();
            state.summaryFrame.readBeforeInit.addAll(savedSummaryReads);
        }
        return type;
    }

    private void checkCallFieldPreconditionsAndApplyEffects(MethodCall call, MethodResolution resolution) {
        MethodSymbol method = resolution.method;
        if (method == null || method.summary == null) {
            return;
        }
        if (summaryMode) {
            SummaryFrame frame = state.summaryFrame;
            if (frame != null && receiverAffectsThis(resolution.receiver, method)) {
                for (String key : method.summary.readBeforeInit) {
                    if (!state.thisInitializedFields.contains(key)) {
                        frame.readBeforeInit.add(key);
                    }
                }
                state.thisInitializedFields.addAll(method.summary.assignedOnExit);
            }
            return;
        }

        if (receiverAffectsThis(resolution.receiver, method)) {
            for (String key : method.summary.readBeforeInit) {
                if (!state.thisInitializedFields.contains(key) && state.strictThisFieldCheck) {
                    addError(call.getLine(), fieldNameFromKey(key) + " is uninitialized");
                }
            }
            state.thisInitializedFields.addAll(method.summary.assignedOnExit);
            return;
        }

        Map<String, Boolean> receiverState = receiverFieldState(resolution.receiver);
        if (receiverState != null) {
            for (String key : method.summary.readBeforeInit) {
                if (!receiverState.getOrDefault(key, false)) {
                    addError(call.getLine(), fieldNameFromKey(key) + " is uninitialized");
                }
            }
            for (String key : method.summary.assignedOnExit) {
                receiverState.put(key, true);
            }
        }
    }

    private boolean receiverAffectsThis(Receiver receiver, MethodSymbol method) {
        if (receiver.kind == ReceiverKind.NONE) {
            return method.owner == currentOwner || isIncludedReachable(currentOwner, method.owner, new LinkedHashSet<>());
        }
        return receiver.kind == ReceiverKind.THIS;
    }

    private Map<String, Boolean> receiverFieldState(Receiver receiver) {
        if (receiver == null) {
            return null;
        }
        if (receiver.kind == ReceiverKind.LOCAL_OBJECT && receiver.localName != null) {
            return state.objectInitializedFields.get(receiver.localName);
        }
        if (receiver.kind == ReceiverKind.THIS) {
            LinkedHashMap<String, Boolean> map = new LinkedHashMap<>();
            TypeDef root = receiver.typeDef == null ? currentOwner : receiver.typeDef;
            if (root != null) {
                for (FieldSymbol field : allFields(root)) {
                    map.put(field.key(), state.thisInitializedFields.contains(field.key()));
                }
            }
            return new ThisStateMap(map);
        }
        return null;
    }

    private Receiver resolveReceiver(Location instance, boolean emitDiagnostics) {
        if (instance == null) {
            return Receiver.none();
        }
        if (instance instanceof ThisLoc) {
            TypeInfo type = resolveLocationForRead(instance).type;
            TypeDef def = type.isError ? currentOwner : types.get(type.name);
            return Receiver.thisReceiver(def == null ? currentOwner : def);
        }
        if (instance instanceof SimpleLoc) {
            String name = ((SimpleLoc) instance).getId().getName();
            VarSymbol local = resolveLocal(name);
            if (local != null) {
                if (!local.initialized && local.type.isPrimitive() && emitDiagnostics && !summaryMode) {
                    addError(instance.getLine(), name + " is uninitialized");
                }
                TypeDef def = local.type.isPrimitive() ? null : types.get(local.type.name);
                return Receiver.localObject(def, name);
            }
            TypeDef typeDef = types.get(name);
            if (typeDef != null) {
                return Receiver.typeName(typeDef);
            }
            FieldSymbol field = lookupField(currentOwner, name, new LinkedHashSet<>());
            if (field != null) {
                if (field.isPrivate && !isPrivateAccessAllowed(field.owner, Receiver.thisReceiver(currentOwner))) {
                    if (emitDiagnostics && !summaryMode) {
                        addError(instance.getLine(), name + " is private");
                    }
                }
                TypeDef def = field.type.isPrimitive() ? null : types.get(field.type.name);
                return Receiver.localObject(def, null);
            }
            if (emitDiagnostics && !summaryMode) {
                addError(instance.getLine(), name + " not declared");
            }
            return Receiver.error();
        }
        TypeInfo type = resolveLocationForRead(instance).type;
        if (!type.isError && !type.isPrimitive()) {
            return Receiver.localObject(types.get(type.name), null);
        }
        return Receiver.error();
    }

    private ArrayList<MethodSymbol> lookupGlobalMethods(String methodName) {
        ArrayList<MethodSymbol> result = new ArrayList<>();
        for (TypeDef typeDef : types.values()) {
            ArrayList<MethodSymbol> methods = typeDef.methods.get(methodName);
            if (methods != null) {
                result.addAll(methods);
            }
        }
        return result;
    }

    private MethodSymbol selectMethod(TypeDef owner, String name, List<Expression> args, int line, boolean emit) {
        MethodCall synthetic = new MethodCall(new Identifier(name));
        synthetic.setLine(line);
        for (Expression arg : args) {
            synthetic.addArgument(arg);
        }
        Receiver receiver = Receiver.typeName(owner);
        ArrayList<MethodSymbol> candidates = lookupMethods(owner, name, new LinkedHashSet<>());
        if (candidates.isEmpty()) {
            return null;
        }
        ArrayList<TypeInfo> argTypes = new ArrayList<>();
        for (Expression arg : args) {
            argTypes.add(typeOfExpressionWithoutDiagnostics(arg));
        }
        MethodSymbol firstSameCount = null;
        MethodSymbol best = null;
        int bestCost = Integer.MAX_VALUE;
        for (MethodSymbol candidate : candidates) {
            if (candidate.parameters.size() != argTypes.size()) {
                continue;
            }
            if (firstSameCount == null) {
                firstSameCount = candidate;
            }
            int cost = 0;
            boolean ok = true;
            for (int i = 0; i < argTypes.size(); i++) {
                int itemCost = conversionCost(argTypes.get(i), candidate.parameters.get(i).type);
                if (itemCost == Integer.MAX_VALUE) {
                    ok = false;
                    break;
                }
                cost += itemCost;
            }
            if (ok && cost < bestCost) {
                best = candidate;
                bestCost = cost;
            }
        }
        if (best != null) {
            return best;
        }
        if (emit && !summaryMode) {
            if (firstSameCount == null) {
                addError(line, "Argument count mismatch for method " + name + ". Expected " + candidates.get(0).parameters.size() + ", got " + args.size());
            } else {
                for (int i = 0; i < argTypes.size(); i++) {
                    TypeInfo expected = firstSameCount.parameters.get(i).type;
                    TypeInfo actual = argTypes.get(i);
                    if (!actual.isError && !isAssignable(actual, expected)) {
                        addError(line, "Argument type mismatch for method " + name + ", parameter " + (i + 1) + ". Expected " + expected + ", got " + actual);
                        break;
                    }
                }
            }
        }
        return firstSameCount == null ? candidates.get(0) : firstSameCount;
    }

    private LocationTarget resolveLocationForRead(Location loc) {
        return resolveLocation(loc, LocationUse.READ);
    }

    private LocationTarget resolveLocationForAssignment(Location loc) {
        return resolveLocation(loc, LocationUse.WRITE);
    }

    private LocationTarget resolveLocation(Location loc, LocationUse use) {
        if (loc == null) {
            return LocationTarget.error();
        }
        if (loc instanceof MethodCallLoc) {
            TypeInfo type = evalMethodCall(((MethodCallLoc) loc).getMethodCall(), ReadContext.VALUE);
            return new LocationTarget(type, null, null, null);
        }
        if (loc instanceof SimpleLoc) {
            return resolveSimpleLoc((SimpleLoc) loc, use);
        }
        if (loc instanceof ThisLoc) {
            return resolveThisLoc((ThisLoc) loc, use);
        }
        if (loc instanceof MemberLoc) {
            return resolveMemberLoc((MemberLoc) loc, use);
        }
        return LocationTarget.error();
    }

    private LocationTarget resolveSimpleLoc(SimpleLoc loc, LocationUse use) {
        String name = loc.getId().getName();
        VarSymbol local = resolveLocal(name);
        if (local != null) {
            if (use == LocationUse.READ && !local.initialized && local.type.isPrimitive() && !summaryMode) {
                addError(loc.getLine(), name + " is uninitialized");
            }
            return new LocationTarget(local.type, local, null, local.name);
        }

        FieldSymbol field = lookupField(currentOwner, name, new LinkedHashSet<>());
        if (field != null) {
            Receiver thisReceiver = Receiver.thisReceiver(currentOwner);
            if (field.isPrivate && !isPrivateAccessAllowed(field.owner, thisReceiver) && !summaryMode) {
                addError(loc.getLine(), name + " is private");
            }
            if (use == LocationUse.READ) {
                readThisField(field, loc.getLine());
            }
            return new LocationTarget(field.type, null, field, null);
        }

        TypeDef typeDef = types.get(name);
        if (typeDef != null) {
            return new LocationTarget(TypeInfo.user(name), null, null, null);
        }

        if (!summaryMode) {
            addError(loc.getLine(), name + " not declared");
        }
        return LocationTarget.error();
    }

    private LocationTarget resolveThisLoc(ThisLoc loc, LocationUse use) {
        if (currentOwner == null) {
            return LocationTarget.error();
        }
        if (loc.getLoc() == null) {
            return new LocationTarget(TypeInfo.user(currentOwner.name), null, null, null);
        }
        ArrayList<String> chain = flattenLocation(loc.getLoc());
        if (chain.isEmpty()) {
            return new LocationTarget(TypeInfo.user(currentOwner.name), null, null, null);
        }
        return resolveChainFromType(currentOwner, chain, use, true, loc.getLine(), null);
    }

    private LocationTarget resolveMemberLoc(MemberLoc loc, LocationUse use) {
        ArrayList<String> chain = flattenLocation(loc);
        if (chain.isEmpty()) {
            return LocationTarget.error();
        }
        String first = chain.remove(0);
        VarSymbol local = resolveLocal(first);
        TypeDef baseType = null;
        String baseLocalName = null;
        boolean ownerAccess = false;
        if (local != null) {
            baseLocalName = local.name;
            if (!local.initialized && local.type.isPrimitive() && use == LocationUse.READ && !summaryMode) {
                addError(loc.getLine(), first + " is uninitialized");
            }
            if (local.type.isPrimitive()) {
                if (!chain.isEmpty() && !summaryMode) {
                    addError(loc.getLine(), chain.get(0) + " not declared");
                }
                return LocationTarget.error();
            }
            baseType = types.get(local.type.name);
        } else if (types.containsKey(first)) {
            baseType = types.get(first);
        } else {
            FieldSymbol field = lookupField(currentOwner, first, new LinkedHashSet<>());
            if (field != null) {
                if (field.type.isPrimitive()) {
                    if (!chain.isEmpty() && !summaryMode) {
                        addError(loc.getLine(), chain.get(0) + " not declared");
                        return LocationTarget.error();
                    }
                    return new LocationTarget(field.type, null, field, null);
                }
                baseType = types.get(field.type.name);
                ownerAccess = field.owner == currentOwner;
                if (use == LocationUse.READ) {
                    readThisField(field, loc.getLine());
                }
            } else {
                if (!summaryMode) {
                    addError(loc.getLine(), first + " not declared");
                }
                return LocationTarget.error();
            }
        }
        if (baseType == null) {
            return LocationTarget.error();
        }
        return resolveChainFromType(baseType, chain, use, ownerAccess, loc.getLine(), baseLocalName);
    }

    private LocationTarget resolveChainFromType(TypeDef baseType, ArrayList<String> chain, LocationUse use, boolean ownerAccess, int line, String baseLocalName) {
        TypeDef current = baseType;
        FieldSymbol lastField = null;
        for (int i = 0; i < chain.size(); i++) {
            String name = chain.get(i);
            FieldSymbol field = lookupField(current, name, new LinkedHashSet<>());
            if (field == null) {
                if (!summaryMode) {
                    addError(line, name + " not declared");
                }
                return LocationTarget.error();
            }
            boolean accessAllowed = ownerAccess && field.owner == currentOwner;
            if (field.isPrivate && !accessAllowed && !summaryMode) {
                addError(line, name + " is private");
            }
            boolean finalMember = (i == chain.size() - 1);
            if (finalMember) {
                if (use == LocationUse.READ) {
                    readFieldOnReceiver(field, line, baseLocalName, ownerAccess && baseType == currentOwner);
                }
                lastField = field;
            } else {
                if (field.type.isPrimitive()) {
                    if (!summaryMode && i + 1 < chain.size()) {
                        addError(line, chain.get(i + 1) + " not declared");
                    }
                    return LocationTarget.error();
                }
                if (baseLocalName != null) {
                    Map<String, Boolean> obj = state.objectInitializedFields.get(baseLocalName);
                    if (obj != null && !obj.getOrDefault(field.key(), false) && use == LocationUse.READ && !summaryMode) {
                        addError(line, field.name + " is uninitialized");
                    }
                } else if (ownerAccess || baseType == currentOwner) {
                    readThisField(field, line);
                }
                current = types.get(field.type.name);
                if (current == null) {
                    return LocationTarget.error();
                }
            }
        }
        if (lastField == null) {
            return new LocationTarget(TypeInfo.user(baseType.name), null, null, baseLocalName);
        }
        return new LocationTarget(lastField.type, null, lastField, baseLocalName);
    }

    private ArrayList<String> flattenLocation(Location loc) {
        ArrayList<String> result = new ArrayList<>();
        flattenLocationInto(loc, result);
        return result;
    }

    private void flattenLocationInto(Location loc, List<String> out) {
        if (loc instanceof SimpleLoc) {
            out.add(((SimpleLoc) loc).getId().getName());
        } else if (loc instanceof MemberLoc) {
            MemberLoc memberLoc = (MemberLoc) loc;
            out.add(memberLoc.getMemberName().getName());
            flattenLocationInto(memberLoc.getLoc(), out);
        } else if (loc instanceof ThisLoc) {
            out.add("this");
            if (((ThisLoc) loc).getLoc() != null) {
                flattenLocationInto(((ThisLoc) loc).getLoc(), out);
            }
        }
    }

    private void readThisField(FieldSymbol field, int line) {
        if (summaryMode) {
            if (!state.thisInitializedFields.contains(field.key())) {
                state.summaryFrame.readBeforeInit.add(field.key());
            }
            return;
        }
        if (!state.thisInitializedFields.contains(field.key()) && state.strictThisFieldCheck) {
            addError(line, field.name + " is uninitialized");
        }
    }

    private void readFieldOnReceiver(FieldSymbol field, int line, String baseLocalName, boolean thisAccess) {
        if (baseLocalName != null) {
            Map<String, Boolean> obj = state.objectInitializedFields.get(baseLocalName);
            if (obj != null && !obj.getOrDefault(field.key(), false) && !summaryMode) {
                addError(line, field.name + " is uninitialized");
            }
        } else if (thisAccess) {
            readThisField(field, line);
        }
    }

    private boolean isFieldInitialized(LocationTarget target) {
        if (state == null || target == null || target.field == null) {
            return false;
        }
        if (target.baseLocalName != null) {
            Map<String, Boolean> objectState = state.objectInitializedFields.get(target.baseLocalName);
            return objectState != null && objectState.getOrDefault(target.field.key(), false);
        }
        return state.thisInitializedFields.contains(target.field.key());
    }

    private void markFieldInitialized(LocationTarget target) {
        if (state == null || target == null || target.field == null) {
            return;
        }
        if (target.baseLocalName != null) {
            TypeDef root = null;
            VarSymbol local = resolveLocal(target.baseLocalName);
            if (local != null && !local.type.isPrimitive()) {
                root = types.get(local.type.name);
            }
            TypeDef resolvedRoot = root;
            Map<String, Boolean> objectState = state.objectInitializedFields.computeIfAbsent(
                    target.baseLocalName, key -> freshFieldMap(resolvedRoot, false));
            objectState.put(target.field.key(), true);
        } else {
            markFieldInitialized(target.field.key());
        }
    }

    private void markFieldInitialized(String key) {
        if (state != null) {
            state.thisInitializedFields.add(key);
        }
    }

    private IdentityHashMap<VarSymbol, Boolean> snapshotLocalInitialization() {
        IdentityHashMap<VarSymbol, Boolean> snapshot = new IdentityHashMap<>();
        for (Scope scope : scopes) {
            for (VarSymbol symbol : scope.locals.values()) {
                snapshot.put(symbol, symbol.initialized);
            }
        }
        return snapshot;
    }

    private void restoreLocalInitialization(IdentityHashMap<VarSymbol, Boolean> snapshot) {
        for (Map.Entry<VarSymbol, Boolean> entry : snapshot.entrySet()) {
            entry.getKey().initialized = entry.getValue();
        }
    }

    private void mergeLocalInitialization(
            IdentityHashMap<VarSymbol, Boolean> before,
            IdentityHashMap<VarSymbol, Boolean> thenState,
            IdentityHashMap<VarSymbol, Boolean> elseState,
            boolean hasElse) {
        for (Map.Entry<VarSymbol, Boolean> entry : before.entrySet()) {
            VarSymbol symbol = entry.getKey();
            boolean beforeValue = entry.getValue();
            boolean thenValue = thenState.getOrDefault(symbol, beforeValue);
            boolean elseValue = elseState.getOrDefault(symbol, beforeValue);
            symbol.initialized = hasElse ? (thenValue && elseValue) : (beforeValue && thenValue);
        }
    }

    private VarSymbol resolveLocal(String name) {
        for (Scope scope : scopes) {
            VarSymbol symbol = scope.locals.get(name);
            if (symbol != null) {
                return symbol;
            }
        }
        return null;
    }

    private FieldSymbol lookupField(TypeDef owner, String name, Set<String> seen) {
        if (owner == null || !seen.add(owner.name)) {
            return null;
        }
        FieldSymbol direct = owner.fields.get(name);
        if (direct != null) {
            return direct;
        }
        for (String include : owner.includes()) {
            TypeDef included = types.get(include);
            FieldSymbol found = lookupField(included, name, seen);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private ArrayList<MethodSymbol> lookupMethods(TypeDef owner, String name, Set<String> seen) {
        ArrayList<MethodSymbol> result = new ArrayList<>();
        if (owner == null || !seen.add(owner.name)) {
            return result;
        }
        ArrayList<MethodSymbol> direct = owner.methods.get(name);
        if (direct != null) {
            result.addAll(direct);
        }
        for (String include : owner.includes()) {
            TypeDef included = types.get(include);
            result.addAll(lookupMethods(included, name, seen));
        }
        return result;
    }

    private List<FieldSymbol> allFields(TypeDef owner) {
        LinkedHashMap<String, FieldSymbol> result = new LinkedHashMap<>();
        collectFields(owner, result, new LinkedHashSet<>());
        return new ArrayList<>(result.values());
    }

    private void collectFields(TypeDef owner, Map<String, FieldSymbol> result, Set<String> seen) {
        if (owner == null || !seen.add(owner.name)) {
            return;
        }
        for (FieldSymbol field : owner.fields.values()) {
            result.putIfAbsent(field.key(), field);
        }
        for (String include : owner.includes()) {
            collectFields(types.get(include), result, seen);
        }
    }

    private boolean isPrivateAccessAllowed(TypeDef memberOwner, Receiver receiver) {
        if (memberOwner == null || currentOwner == null) {
            return false;
        }
        if (memberOwner == currentOwner) {
            return true;
        }
        return receiver != null && receiver.kind == ReceiverKind.THIS && memberOwner == currentOwner;
    }

    private boolean isIncludedReachable(TypeDef from, TypeDef target, Set<String> seen) {
        if (from == null || target == null || !seen.add(from.name)) {
            return false;
        }
        for (String include : from.includes()) {
            TypeDef included = types.get(include);
            if (included == target || isIncludedReachable(included, target, seen)) {
                return true;
            }
        }
        return false;
    }

    private List<MethodSymbol> allMethods() {
        ArrayList<MethodSymbol> result = new ArrayList<>();
        for (TypeDef typeDef : types.values()) {
            for (ArrayList<MethodSymbol> overloads : typeDef.methods.values()) {
                result.addAll(overloads);
            }
        }
        return result;
    }

    // ---------------------------------------------------------------------
    // Pass 4: bonus reachability and pruning
    // ---------------------------------------------------------------------

    private void runReachabilityOptimization() {
        LinkedHashSet<String> starts = new LinkedHashSet<>();
        for (TypeDef typeDef : types.values()) {
            if (typeDef.methods.containsKey("main")) {
                starts.add(typeDef.name);
            }
        }
        if (starts.isEmpty()) {
            return;
        }

        LinkedHashSet<String> reachable = new LinkedHashSet<>();
        ArrayDeque<String> queue = new ArrayDeque<>();
        for (String start : starts) {
            if (reachable.add(start)) {
                queue.add(start);
            }
        }
        while (!queue.isEmpty()) {
            String name = queue.removeFirst();
            TypeDef typeDef = types.get(name);
            if (typeDef == null) {
                continue;
            }
            LinkedHashSet<String> edges = collectReachabilityEdges(typeDef);
            for (String edge : edges) {
                if (types.containsKey(edge) && reachable.add(edge)) {
                    queue.add(edge);
                }
            }
        }
        reachableTypeNames = reachable;

        for (TypeDef typeDef : types.values()) {
            if (!reachable.contains(typeDef.name)) {
                addWarning(typeDef.line(), typeDef.name + " is unreachable");
            }
        }
        pruneUnreachable(reachable);
    }

    private LinkedHashSet<String> collectReachabilityEdges(TypeDef typeDef) {
        LinkedHashSet<String> edges = new LinkedHashSet<>();
        edges.addAll(typeDef.includes());
        for (FieldSymbol field : typeDef.fields.values()) {
            addTypeEdge(edges, field.type);
        }
        for (ArrayList<MethodSymbol> overloads : typeDef.methods.values()) {
            for (MethodSymbol method : overloads) {
                addTypeEdge(edges, method.returnType);
                for (VarSymbol param : method.parameters) {
                    addTypeEdge(edges, param.type);
                }
                collectEdgesFromStatement(method.methodAst.getBody(), edges);
            }
        }
        return edges;
    }

    private void collectEdgesFromStatement(Statement statement, Set<String> edges) {
        if (statement == null) return;
        if (statement instanceof Block) {
            for (Statement st : ((Block) statement).getStatements()) collectEdgesFromStatement(st, edges);
        } else if (statement instanceof VarDeclStmt) {
            VarDeclStmt v = (VarDeclStmt) statement;
            addTypeEdge(edges, declaredTypeOfVar(v.getVar()));
            if (v.getVar().getConstructorCall() != null) collectEdgesFromExpression(v.getVar().getConstructorCall(), edges);
            collectEdgesFromExpression(v.getInitial(), edges);
        } else if (statement instanceof AssignStmt) {
            collectEdgesFromExpression(((AssignStmt) statement).getLeft(), edges);
            collectEdgesFromExpression(((AssignStmt) statement).getRight(), edges);
        } else if (statement instanceof MethodCallStmt) {
            collectEdgesFromExpression(((MethodCallStmt) statement).getMethodCall(), edges);
        } else if (statement instanceof ReturnStmt) {
            collectEdgesFromExpression(((ReturnStmt) statement).getValue(), edges);
        } else if (statement instanceof IfStmt) {
            IfStmt ifStmt = (IfStmt) statement;
            collectEdgesFromExpression(ifStmt.getCondition(), edges);
            collectEdgesFromStatement(ifStmt.getThenBranch(), edges);
            collectEdgesFromStatement(ifStmt.getElseBranch(), edges);
        } else if (statement instanceof ForStmt) {
            ForStmt forStmt = (ForStmt) statement;
            for (Statement init : forStmt.getInitializers()) collectEdgesFromStatement(init, edges);
            collectEdgesFromExpression(forStmt.getCondition(), edges);
            for (AssignStmt updater : forStmt.getUpdaters()) collectEdgesFromStatement(updater, edges);
            collectEdgesFromStatement(forStmt.getBody(), edges);
        } else if (statement instanceof WhileStmt) {
            collectEdgesFromExpression(((WhileStmt) statement).getCondition(), edges);
            collectEdgesFromStatement(((WhileStmt) statement).getBody(), edges);
        } else if (statement instanceof InputStmt) {
            collectEdgesFromExpression(((InputStmt) statement).getLoc(), edges);
        } else if (statement instanceof OutputStmt) {
            collectEdgesFromExpression(((OutputStmt) statement).getValue(), edges);
        }
    }

    private void collectEdgesFromExpression(Expression expr, Set<String> edges) {
        if (expr == null) return;
        if (expr instanceof ConstructorCall) {
            ConstructorCall c = (ConstructorCall) expr;
            edges.add(c.getName().getName());
            for (Expression arg : c.getArguments()) collectEdgesFromExpression(arg, edges);
        } else if (expr instanceof MethodCall) {
            MethodCall call = (MethodCall) expr;
            MethodResolution resolution = resolveMethodCall(call, false);
            if (resolution.method != null) edges.add(resolution.method.owner.name);
            collectEdgesFromExpression(call.getInstance(), edges);
            for (Expression arg : call.getArguments()) collectEdgesFromExpression(arg, edges);
        } else if (expr instanceof MemberLoc) {
            for (String part : flattenLocation((Location) expr)) {
                if (types.containsKey(part)) edges.add(part);
            }
        } else if (expr instanceof ThisLoc) {
            ThisLoc thisLoc = (ThisLoc) expr;
            if (thisLoc.getLoc() != null) collectEdgesFromExpression(thisLoc.getLoc(), edges);
        } else if (expr instanceof ParanthesisExpr) {
            collectEdgesFromExpression(((ParanthesisExpr) expr).getExpression(), edges);
        } else if (expr instanceof UnaryExpression) {
            collectEdgesFromExpression(((UnaryExpression) expr).getExpression(), edges);
        } else if (expr instanceof UnaryOpExpr) {
            collectEdgesFromExpression(((UnaryOpExpr) expr).getOperand(), edges);
        } else if (expr instanceof BinaryExpression) {
            collectEdgesFromExpression(((BinaryExpression) expr).getLeftOperand(), edges);
            collectEdgesFromExpression(((BinaryExpression) expr).getRightOperand(), edges);
        }
    }

    private void addTypeEdge(Set<String> edges, TypeInfo type) {
        if (type != null && !type.isPrimitive() && !type.isError) {
            edges.add(type.name);
        }
    }

    private void pruneUnreachable(Set<String> reachable) {
        ArrayList<TopLevelDecl> kept = new ArrayList<>();
        for (TopLevelDecl decl : program.getTopLevelDeclarations()) {
            String name = null;
            if (decl instanceof ModuleDecl) {
                name = ((ModuleDecl) decl).getModule().getName().getName();
            } else if (decl instanceof StructDecl) {
                name = ((StructDecl) decl).getStruct().getName().getName();
            }
            if (name == null || reachable.contains(name)) {
                kept.add(decl);
            }
        }
        program.setTopLevelDeclarations(kept);
    }

    // ---------------------------------------------------------------------
    // Visitor overrides: delegate to semantic routines where useful.
    // ---------------------------------------------------------------------

    @Override
    public Void visit(Program program) {
        analyze();
        return null;
    }

    @Override
    public Void visit(Block block) {
        visitBlock(block);
        return null;
    }

    @Override
    public Void visit(VarDeclStmt varDeclStmt) {
        declareLocal(varDeclStmt.getVar(), varDeclStmt.getInitial());
        return null;
    }

    @Override
    public Void visit(AssignStmt assignStmt) {
        analyzeAssignment(assignStmt);
        return null;
    }

    @Override
    public Void visit(MethodCallStmt methodCallStmt) {
        evalMethodCall(methodCallStmt.getMethodCall(), ReadContext.VALUE);
        return null;
    }

    @Override
    public Void visit(ReturnStmt returnStmt) {
        analyzeReturn(returnStmt);
        return null;
    }

    @Override
    public Void visit(IfStmt ifStmt) {
        analyzeIf(ifStmt);
        return null;
    }

    @Override
    public Void visit(ForStmt forStmt) {
        analyzeFor(forStmt);
        return null;
    }

    @Override
    public Void visit(WhileStmt whileStmt) {
        analyzeWhile(whileStmt);
        return null;
    }

    @Override
    public Void visit(InputStmt inputStmt) {
        analyzeInput(inputStmt);
        return null;
    }

    @Override
    public Void visit(OutputStmt outputStmt) {
        evalExpression(outputStmt.getValue(), ReadContext.VALUE);
        return null;
    }

    // ---------------------------------------------------------------------
    // Diagnostics
    // ---------------------------------------------------------------------

    private void addError(int line, String text) {
        if (summaryMode) {
            return;
        }
        addDiagnostic(false, line, "Line " + line + " : " + text);
    }

    private void addWarning(int line, String text) {
        addDiagnostic(true, line, "Warning Line " + line + " : " + text);
    }

    private void addDiagnostic(boolean warning, int line, String message) {
        if (line < 0) {
            line = 0;
        }
        // Report errors per syntactic use.  The official samples expect two
        // identical undeclared-variable diagnostics when the same undeclared
        // identifier is used twice on one source line, e.g. as both LHS and
        // RHS argument.  Warnings remain de-duplicated.
        if (!warning) {
            diagnostics.add(new Diagnostic(false, line, diagnosticSeq++, message));
            return;
        }
        String key = warning + "|" + line + "|" + message;
        if (diagnosticKeys.add(key)) {
            diagnostics.add(new Diagnostic(true, line, diagnosticSeq++, message));
        }
    }

    private static String fieldNameFromKey(String key) {
        int idx = key.lastIndexOf('.');
        return idx >= 0 ? key.substring(idx + 1) : key;
    }

    // ---------------------------------------------------------------------
    // Data classes
    // ---------------------------------------------------------------------

    private enum TypeKind { MODULE, STRUCT }
    private enum LocationUse { READ, WRITE }
    private enum ReadContext { VALUE, TYPE_ONLY }
    private enum ReceiverKind { NONE, THIS, LOCAL_OBJECT, TYPE_NAME, ERROR }

    private static final class Diagnostic {
        final boolean warning;
        final int line;
        final int seq;
        final String message;
        Diagnostic(boolean warning, int line, int seq, String message) {
            this.warning = warning;
            this.line = line;
            this.seq = seq;
            this.message = message;
        }
    }

    private static final class TypeInfo {
        final String name;
        final boolean isError;
        private TypeInfo(String name, boolean isError) {
            this.name = name;
            this.isError = isError;
        }
        static TypeInfo primitive(String name) { return new TypeInfo(name, false); }
        static TypeInfo user(String name) { return new TypeInfo(name, false); }
        static TypeInfo error() { return new TypeInfo("<error>", true); }
        boolean isPrimitive() {
            return !isError && (name.equals("int") || name.equals("float") || name.equals("double") || name.equals("char") || name.equals("bool") || name.equals("void"));
        }
        boolean isNumeric() {
            return name.equals("int") || name.equals("float") || name.equals("double");
        }
        @Override public String toString() { return name; }
        @Override public boolean equals(Object o) {
            if (!(o instanceof TypeInfo)) return false;
            TypeInfo other = (TypeInfo) o;
            return isError == other.isError && Objects.equals(name, other.name);
        }
        @Override public int hashCode() { return Objects.hash(name, isError); }
    }

    private final class TypeDef {
        final String name;
        final TypeKind kind;
        final Module moduleAst;
        final Struct structAst;
        final LinkedHashMap<String, FieldSymbol> fields = new LinkedHashMap<>();
        final LinkedHashMap<String, ArrayList<MethodSymbol>> methods = new LinkedHashMap<>();
        final ArrayList<String> memberOrder = new ArrayList<>();
        TypeDef(String name, TypeKind kind, Module moduleAst, Struct structAst) {
            this.name = name;
            this.kind = kind;
            this.moduleAst = moduleAst;
            this.structAst = structAst;
        }
        List<Member> getMembers() {
            return kind == TypeKind.MODULE ? moduleAst.getMembers() : structAst.getMembers();
        }
        List<String> includes() {
            ArrayList<String> result = new ArrayList<>();
            if (moduleAst != null) {
                for (Identifier id : moduleAst.getIncludes()) result.add(id.getName());
            }
            return result;
        }
        int line() { return kind == TypeKind.MODULE ? moduleAst.getLine() : structAst.getLine(); }
    }

    private static class VarSymbol {
        final String name;
        final TypeInfo type;
        final boolean mutable;
        boolean initialized;
        final int line;
        final boolean field;
        final FieldSymbol fieldSymbol;
        VarSymbol(String name, TypeInfo type, boolean mutable, boolean initialized, int line, boolean field, FieldSymbol fieldSymbol) {
            this.name = name;
            this.type = type;
            this.mutable = mutable;
            this.initialized = initialized;
            this.line = line;
            this.field = field;
            this.fieldSymbol = fieldSymbol;
        }
        VarSymbol copy() { return new VarSymbol(name, type, mutable, initialized, line, field, fieldSymbol); }
    }

    private static final class FieldSymbol {
        final String name;
        final TypeInfo type;
        final boolean mutable;
        final boolean isPrivate;
        final int line;
        final TypeDef owner;
        final Var varAst;
        FieldSymbol(String name, TypeInfo type, boolean mutable, boolean isPrivate, int line, TypeDef owner, Var varAst) {
            this.name = name;
            this.type = type;
            this.mutable = mutable;
            this.isPrivate = isPrivate;
            this.line = line;
            this.owner = owner;
            this.varAst = varAst;
        }
        String key() { return owner.name + "." + name; }
    }

    private static final class MethodSymbol {
        final String name;
        final TypeInfo returnType;
        final boolean isPrivate;
        final int line;
        final TypeDef owner;
        final Method methodAst;
        final ArrayList<VarSymbol> parameters = new ArrayList<>();
        MethodSummary summary = new MethodSummary();
        MethodSymbol(String name, TypeInfo returnType, boolean isPrivate, int line, TypeDef owner, Method methodAst) {
            this.name = name;
            this.returnType = returnType;
            this.isPrivate = isPrivate;
            this.line = line;
            this.owner = owner;
            this.methodAst = methodAst;
        }
        ArrayList<TypeInfo> parameterTypes() {
            ArrayList<TypeInfo> result = new ArrayList<>();
            for (VarSymbol parameter : parameters) result.add(parameter.type);
            return result;
        }
        boolean sameSignature(MethodSymbol other) {
            return name.equals(other.name) && parameterTypes().equals(other.parameterTypes());
        }
    }

    private static final class MethodSummary {
        final LinkedHashSet<String> readBeforeInit = new LinkedHashSet<>();
        final LinkedHashSet<String> assignedOnExit = new LinkedHashSet<>();
        MethodSummary copy() {
            MethodSummary c = new MethodSummary();
            c.readBeforeInit.addAll(readBeforeInit);
            c.assignedOnExit.addAll(assignedOnExit);
            return c;
        }
        @Override public boolean equals(Object o) {
            if (!(o instanceof MethodSummary)) return false;
            MethodSummary other = (MethodSummary) o;
            return readBeforeInit.equals(other.readBeforeInit) && assignedOnExit.equals(other.assignedOnExit);
        }
        @Override public int hashCode() { return Objects.hash(readBeforeInit, assignedOnExit); }
    }

    private static final class SummaryFrame {
        final Map<MethodSymbol, MethodSummary> previous;
        final LinkedHashSet<String> readBeforeInit = new LinkedHashSet<>();
        SummaryFrame(Map<MethodSymbol, MethodSummary> previous) { this.previous = previous; }
    }

    private static final class Scope {
        final LinkedHashMap<String, VarSymbol> locals = new LinkedHashMap<>();
    }

    private static class AnalysisState {
        final LinkedHashSet<String> thisInitializedFields = new LinkedHashSet<>();
        final LinkedHashMap<String, Map<String, Boolean>> objectInitializedFields = new LinkedHashMap<>();
        boolean strictThisFieldCheck;
        SummaryFrame summaryFrame;

        static AnalysisState forMethod(MethodSymbol method, boolean entryMain) {
            AnalysisState state = new AnalysisState();
            state.strictThisFieldCheck = entryMain;
            return state;
        }
        AnalysisState copy() {
            AnalysisState c = new AnalysisState();
            c.thisInitializedFields.addAll(thisInitializedFields);
            for (Map.Entry<String, Map<String, Boolean>> e : objectInitializedFields.entrySet()) {
                c.objectInitializedFields.put(e.getKey(), new LinkedHashMap<>(e.getValue()));
            }
            c.strictThisFieldCheck = strictThisFieldCheck;
            c.summaryFrame = summaryFrame;
            return c;
        }
        static AnalysisState mergeAfterIf(AnalysisState before, AnalysisState thenState, AnalysisState elseState, boolean hasElse) {
            AnalysisState merged = before.copy();
            LinkedHashSet<String> fields = new LinkedHashSet<>(thenState.thisInitializedFields);
            fields.retainAll(elseState.thisInitializedFields);
            if (!hasElse) {
                fields.retainAll(before.thisInitializedFields);
            }
            merged.thisInitializedFields.clear();
            merged.thisInitializedFields.addAll(fields);
            LinkedHashSet<String> vars = new LinkedHashSet<>();
            vars.addAll(thenState.objectInitializedFields.keySet());
            vars.addAll(elseState.objectInitializedFields.keySet());
            for (String var : vars) {
                Map<String, Boolean> b = before.objectInitializedFields.getOrDefault(var, Collections.emptyMap());
                Map<String, Boolean> t = thenState.objectInitializedFields.getOrDefault(var, b);
                Map<String, Boolean> e = elseState.objectInitializedFields.getOrDefault(var, b);
                LinkedHashMap<String, Boolean> out = new LinkedHashMap<>();
                LinkedHashSet<String> keys = new LinkedHashSet<>();
                keys.addAll(b.keySet()); keys.addAll(t.keySet()); keys.addAll(e.keySet());
                for (String key : keys) {
                    boolean tv = t.getOrDefault(key, false);
                    boolean ev = e.getOrDefault(key, false);
                    boolean bv = b.getOrDefault(key, false);
                    out.put(key, hasElse ? (tv && ev) : (bv && tv));
                }
                merged.objectInitializedFields.put(var, out);
            }
            return merged;
        }
    }

    private static final class LocationTarget {
        final TypeInfo type;
        final VarSymbol local;
        final FieldSymbol field;
        final String baseLocalName;
        LocationTarget(TypeInfo type, VarSymbol local, FieldSymbol field, String baseLocalName) {
            this.type = type;
            this.local = local;
            this.field = field;
            this.baseLocalName = baseLocalName;
        }
        static LocationTarget error() { return new LocationTarget(ERROR_TYPE, null, null, null); }
    }

    private static final class Receiver {
        final ReceiverKind kind;
        final TypeDef typeDef;
        final String localName;
        private Receiver(ReceiverKind kind, TypeDef typeDef, String localName) {
            this.kind = kind;
            this.typeDef = typeDef;
            this.localName = localName;
        }
        static Receiver none() { return new Receiver(ReceiverKind.NONE, null, null); }
        static Receiver error() { return new Receiver(ReceiverKind.ERROR, null, null); }
        static Receiver thisReceiver(TypeDef typeDef) { return new Receiver(ReceiverKind.THIS, typeDef, null); }
        static Receiver localObject(TypeDef typeDef, String localName) { return new Receiver(ReceiverKind.LOCAL_OBJECT, typeDef, localName); }
        static Receiver typeName(TypeDef typeDef) { return new Receiver(ReceiverKind.TYPE_NAME, typeDef, null); }
    }

    private static final class MethodResolution {
        final MethodSymbol method;
        final Receiver receiver;
        MethodResolution(MethodSymbol method, Receiver receiver) {
            this.method = method;
            this.receiver = receiver;
        }
    }

    private final class ThisStateMap extends LinkedHashMap<String, Boolean> {
        private static final long serialVersionUID = 1L;

        ThisStateMap(Map<String, Boolean> src) { super(src); }
        @Override public Boolean put(String key, Boolean value) {
            if (Boolean.TRUE.equals(value)) {
                state.thisInitializedFields.add(key);
            } else {
                state.thisInitializedFields.remove(key);
            }
            return super.put(key, value);
        }
    }
}
