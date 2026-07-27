package main.visitor;

public class TypeData extends PrintData {
    private String typeStr;

    public TypeData(String typeStr) {
        this.typeStr = typeStr;
    }

    public String getTypeStr() { return typeStr; }
    public void setTypeStr(String typeStr) { this.typeStr = typeStr; }
}
