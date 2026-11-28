package common;

public class InterpreterException extends RuntimeException {
    private int step;
    private int line;

    public InterpreterException(String msg) { this(msg, -1, -1); }
    public InterpreterException(String msg, int step, int line) {
        super(msg); this.step = step; this.line = line;
    }
    public InterpreterException (String message, Throwable cause) {
        super(message, cause);
    }
    public int getStep() { return step; }
    public int getSourceLine() { return line; }
}