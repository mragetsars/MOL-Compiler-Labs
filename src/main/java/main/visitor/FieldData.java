package main.visitor;

public class FieldData extends PrintData {
    private String strType;
    private String name;

    public FieldData(String strType, String name) {
        this.strType = strType;
        this.name = name;
    }

    public String getStrType() { return strType; }
    public void setStrType(String strType) { this.strType = strType; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
}
