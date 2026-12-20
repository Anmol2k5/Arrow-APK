package dev.arrow.practice.calculator;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Independent decimal calculator. No dependence on Arrow's calculator, JS app, or its evaluator. */
public final class Keypad {
    private String entry = "0", operand, operator, lastExpression;
    private boolean finished;
    public String display() { return entry; }
    public String expression() { return lastExpression == null ? "" : lastExpression; }

    public void press(String key) {
        if ("Clear".equals(key)) { entry="0"; operand=operator=lastExpression=null; finished=false;return; }
        if (key.length()==1 && key.charAt(0)>='0' && key.charAt(0)<='9') {
            if (finished) press("Clear");
            if (entry.length()<14) entry="0".equals(entry) ? key : entry+key;
            return;
        }
        if ("+".equals(key) || "−".equals(key) || "×".equals(key) || "÷".equals(key)) {
            if ("Error".equals(entry)) return;
            operand=entry;operator=key;entry="0";finished=false;lastExpression=null;return;
        }
        if (!"=".equals(key) || operand==null || operator==null) return;
        String expr=operand+" "+operator+" "+entry;
        try {
            BigDecimal a=new BigDecimal(operand), b=new BigDecimal(entry), result;
            switch(operator) {
                case "+": result=a.add(b);break;
                case "−": result=a.subtract(b);break;
                case "×": result=a.multiply(b);break;
                default: result=a.divide(b,8,RoundingMode.HALF_UP);
            }
            entry=result.stripTrailingZeros().toPlainString();lastExpression=expr;
        } catch (ArithmeticException e) { entry="Error"; lastExpression=null; }
        operand=operator=null;finished=true;
    }
}
