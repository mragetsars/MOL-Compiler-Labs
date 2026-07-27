package mol.visitor;

import mol.ast.core.Program;
import mol.ast.declarations.Member;
import mol.ast.declarations.Method;
import mol.ast.declarations.MethodDecl;
import mol.ast.declarations.Module;
import mol.ast.declarations.ModuleDecl;
import mol.ast.declarations.Parameter;
import mol.ast.declarations.Struct;
import mol.ast.declarations.StructDecl;
import mol.ast.declarations.TopLevelDecl;
import mol.ast.declarations.Var;
import mol.ast.declarations.VarDecl;
import mol.ast.types.AccessModifier;
import mol.ast.types.Type;

import java.util.ArrayList;
import java.util.List;

public class PrintVisitor extends Visitor<Void> {
    private static final String INDENT = "        ";
    private final List<String> outputLines = new ArrayList<>();
    private boolean batching = false;

    @Override
    public Void visit(Program program) {
        int moduleCount = 0;
        int structCount = 0;
        for (TopLevelDecl decl : program.getTopLevelDeclarations()) {
            if (asModule(decl) != null) {
                moduleCount++;
            } else if (asStruct(decl) != null) {
                structCount++;
            }
        }

        outputLines.clear();
        batching = true;
        emit("program [modules:" + moduleCount + " structs:" + structCount + "]");
        for (TopLevelDecl decl : program.getTopLevelDeclarations()) {
            decl.accept(this);
        }
        batching = false;
        System.out.print(String.join(System.lineSeparator(), outputLines));
        return null;
    }

    @Override
    public Void visit(ModuleDecl moduleDecl) {
        if (moduleDecl.getModule() != null) {
            moduleDecl.getModule().accept(this);
        }
        return null;
    }

    @Override
    public Void visit(StructDecl structDecl) {
        if (structDecl.getStruct() != null) {
            structDecl.getStruct().accept(this);
        }
        return null;
    }

    @Override
    public Void visit(Module module) {
        int methodCount = 0;
        int fieldCount = 0;
        for (Member member : module.getMembers()) {
            if (member instanceof MethodDecl) {
                methodCount++;
            } else if (member instanceof VarDecl) {
                fieldCount++;
            }
        }

        emit(INDENT + "module " + module.getName().getName() +
                " [methods:" + methodCount + " fields:" + fieldCount + "]");
        for (Member member : module.getMembers()) {
            member.accept(this);
        }
        return null;
    }

    @Override
    public Void visit(Struct struct) {
        int fieldCount = 0;
        for (Member member : struct.getMembers()) {
            if (member instanceof VarDecl) {
                fieldCount++;
            }
        }

        emit(INDENT + "struct " + struct.getName().getName() +
                " [fields:" + fieldCount + "]");
        for (Member member : struct.getMembers()) {
            if (member instanceof VarDecl) {
                member.accept(this);
            }
        }
        return null;
    }

    @Override
    public Void visit(MethodDecl methodDecl) {
        Method method = methodDecl.getMethod();
        if (method == null) {
            return null;
        }

        StringBuilder typeBuilder = new StringBuilder();
        typeBuilder.append("(");
        List<String> argTypes = new ArrayList<>();
        for (Parameter parameter : method.getParameters()) {
            argTypes.add(typeToString(parameter.getType()));
        }
        if (argTypes.isEmpty()) {
            typeBuilder.append("void");
        } else {
            typeBuilder.append(String.join("*", argTypes));
        }
        typeBuilder.append(" -> ").append(typeToString(method.getReturnType())).append(")");

        int statementCount = method.getBody() == null ? 0 : method.getBody().getStatements().size();
        emit(INDENT + INDENT + "method " + method.getName().getName() + " " +
                typeBuilder + accessSuffix(methodDecl.getAccessModifier()) +
                " [statements:" + statementCount + "]");
        return null;
    }

    @Override
    public Void visit(VarDecl varDecl) {
        Var var = varDecl.getVar();
        if (var == null) {
            return null;
        }
        emit(INDENT + INDENT + "field " + var.getName().getName() + " " +
                varTypeToString(var) + accessSuffix(varDecl.getAccessModifier()));
        return null;
    }

    private void emit(String line) {
        if (batching) {
            outputLines.add(line);
        } else {
            System.out.println(line);
        }
    }

    private String accessSuffix(AccessModifier accessModifier) {
        if (accessModifier == null) {
            return "";
        }
        return ":" + accessModifier.name().toLowerCase();
    }

    private String typeToString(Type type) {
        return type == null ? "" : type.getStr();
    }

    private String varTypeToString(Var var) {
        if (var.getType() != null) {
            return var.getType().getStr();
        }
        if (var.getConstructorCall() != null) {
            return var.getConstructorCall().getName().getName();
        }
        return "";
    }

    private Module asModule(TopLevelDecl decl) {
        if (decl instanceof Module) {
            return (Module) decl;
        }
        if (decl instanceof ModuleDecl) {
            return ((ModuleDecl) decl).getModule();
        }
        return null;
    }

    private Struct asStruct(TopLevelDecl decl) {
        if (decl instanceof Struct) {
            return (Struct) decl;
        }
        if (decl instanceof StructDecl) {
            return ((StructDecl) decl).getStruct();
        }
        return null;
    }
}
