#!/usr/bin/env python3
"""Regression check for transient Maven errors in the Gradle retry wrapper."""
import os
from pathlib import Path
import subprocess
import tempfile


ROOT = Path(__file__).resolve().parent.parent
WRAPPER = ROOT / "scripts" / "gradle-with-retries.sh"


def main() -> None:
    with tempfile.TemporaryDirectory(prefix="magpie-gradle-retry-") as temporary:
        root = Path(temporary)
        binary = root / "bin"
        binary.mkdir()
        counter = root / "attempts"
        gradle = binary / "gradle"
        gradle.write_text(
            "#!/usr/bin/env bash\n"
            "count=0\n"
            "[[ -f \"$RETRY_COUNTER\" ]] && count=$(<\"$RETRY_COUNTER\")\n"
            "count=$((count + 1))\n"
            "printf '%s' \"$count\" > \"$RETRY_COUNTER\"\n"
            "if ((count == 1)); then\n"
            "  echo 'java.io.IOException: Server returned HTTP response code: 429 for URL: https://repo1.maven.org/maven2/example.jar' >&2\n"
            "  exit 1\n"
            "fi\n"
            "echo 'Gradle retry succeeded'\n",
            encoding="utf-8",
        )
        gradle.chmod(0o755)
        sleep = binary / "sleep"
        sleep.write_text("#!/usr/bin/env bash\nexit 0\n", encoding="utf-8")
        sleep.chmod(0o755)

        env = os.environ.copy()
        env.update(
            PATH=f"{binary}{os.pathsep}{env['PATH']}",
            RETRY_COUNTER=str(counter),
            GRADLE_RETRY_ATTEMPTS="2",
        )
        result = subprocess.run(
            ["bash", str(WRAPPER), "gradle"],
            env=env,
            text=True,
            stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,
            check=False,
        )
        if result.returncode != 0 or counter.read_text(encoding="utf-8") != "2":
            raise SystemExit("HTTP response code 429 was not retried:\n" + result.stdout)
        if "Gradle retry succeeded" not in result.stdout:
            raise SystemExit("the successful retry result was not reported:\n" + result.stdout)
        print("PASS: HTTP response code 429 retries and succeeds on the next Gradle attempt")


if __name__ == "__main__":
    main()
