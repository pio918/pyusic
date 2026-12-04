"""Guards the test suite itself."""
import ast
from pathlib import Path


def test_every_ui_test_actually_runs_its_async_body():
    """A test that defines `async def main()` and forgets `asyncio.run(main())` passes without testing anything."""
    path = Path(__file__).parent / "test_ui.py"
    src = path.read_text()
    forgotten = []
    for n in ast.parse(src).body:
        if isinstance(n, ast.FunctionDef) and n.name.startswith("test_"):
            if any(isinstance(x, ast.AsyncFunctionDef) for x in ast.walk(n)):
                if "asyncio.run(" not in (ast.get_source_segment(src, n) or ""):
                    forgotten.append(n.name)
    assert not forgotten, f"never run their async body: {forgotten}"
