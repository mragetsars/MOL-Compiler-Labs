package main.visitor;

public class MethodData extends PrintData {
    private String strType;
    private String name;
    private int numStmts;

    public MethodData(String strType, String name, int numStmts) {
        this.strType = strType;
        this.name = name;
        this.numStmts = numStmts;
    }

    public String getStrType() { return strType; }
    public void setStrType(String strType) { this.strType = strType; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public int getNumStmts() { return numStmts; }
    public void setNumStmts(int numStmts) { this.numStmts = numStmts; }
}
