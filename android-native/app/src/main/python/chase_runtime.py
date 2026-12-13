"""Bounded Python DSL for CHASE screen automation; not a general-purpose sandbox."""
import ast
import time

ALLOWED = {
    ast.Module, ast.Expr, ast.Assign, ast.Name, ast.Load, ast.Store,
    ast.Constant, ast.Call, ast.If, ast.Compare, ast.Eq, ast.NotEq,
    ast.Gt, ast.GtE, ast.Lt, ast.LtE, ast.BoolOp, ast.And, ast.Or,
    ast.UnaryOp, ast.Not, ast.For, ast.List, ast.Tuple, ast.BinOp,
    ast.Add, ast.Sub, ast.Mult, ast.Pass,
}

def run(source, bridge):
    tree = ast.parse(source, mode="exec")
    for node in ast.walk(tree):
        if type(node) not in ALLOWED:
            raise ValueError("Nem engedélyezett Python művelet: " + type(node).__name__)
        if isinstance(node, ast.Name) and node.id.startswith("__"):
            raise ValueError("Privát név nem használható.")
        if isinstance(node, ast.Call):
            if not isinstance(node.func, ast.Name) or node.func.id not in {
                "screen", "tap", "type_text", "back", "wait", "continue_task",
                "len", "str", "int", "range", "print"
            }:
                raise ValueError("Csak a CHASE automatizálási függvényei hívhatók.")
    output = []
    steps = [0]
    armed = [False]
    def require_step():
        if not armed[0]: raise RuntimeError("A képernyőművelet előtt hívd meg a continue_task() függvényt.")
        armed[0] = False
        steps[0] += 1
        if steps[0] > 20: raise RuntimeError("Egy futás legfeljebb 20 képernyőműveletet végezhet.")
    def screen():
        return bridge.screenText()
    def tap(x, y):
        require_step()
        return bridge.tap(int(x), int(y))
    def type_text(value):
        require_step()
        return bridge.typeText(str(value))
    def back():
        require_step()
        return bridge.back()
    def wait(seconds=1):
        time.sleep(max(0, min(float(seconds), 5)))
    def continue_task():
        if steps[0] >= 20: raise RuntimeError("A feladat elérte a 20 képernyőműveletes korlátot.")
        armed[0] = True
        return steps[0] + 1
    safe = {
        "screen": screen, "tap": tap, "type_text": type_text, "back": back,
        "wait": wait, "continue_task": continue_task,
        "len": len, "str": str, "int": int, "range": lambda n: range(min(max(int(n), 0), 20)),
        "print": lambda *a: output.append(" ".join(map(str, a))),
    }
    exec(compile(tree, "<chase-task>", "exec"), {"__builtins__": {}}, safe)
    return ("\n".join(output) or "A Python-feladat lefutott.")[:4000]
