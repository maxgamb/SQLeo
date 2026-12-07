#!/usr/bin/env python3
"""Opt-in disposable MariaDB integration test; never uses saved SQLeo connections."""
import argparse
import glob
import os
from pathlib import Path
import secrets
import shutil
import subprocess
import tempfile
import time
import uuid

ROOT = Path(__file__).resolve().parents[2]
# Official mariadb:11.4 image tested as MariaDB 11.4.14, pinned for reproducibility.
IMAGE = "mariadb:11.4@sha256:221c31c85c2243416cd7067326bc803694243bcf1d1edd3e655bee3e3124a476"


def command(args, **kwargs):
    return subprocess.run(args, text=True, check=True, **kwargs)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--java", help="Java executable; defaults to installed OpenJDK 21, then java on PATH")
    args = parser.parse_args()
    if not shutil.which("docker"):
        raise SystemExit("Docker is required for this optional integration test.")
    candidates = glob.glob("/usr/lib/jvm/java-21-openjdk-*/bin/java")
    java = args.java or (candidates[0] if candidates else shutil.which("java"))
    if not java:
        raise SystemExit("Install Java 21 before running the integration test.")
    if not (ROOT / "build/test-classes/com/sqleo/integration/MariaDbIntegration.class").exists():
        raise SystemExit("Run ant test-compile first.")
    name = "sqleo-mariadb-it-" + uuid.uuid4().hex[:12]
    build = ROOT / "build"
    # Pull only the official pinned test image. This does not install a server on the host.
    command(["docker", "pull", IMAGE])
    os.umask(0o077)
    with tempfile.TemporaryDirectory(prefix="mariadb-it-", dir=str(build)) as temporary:
        private = Path(temporary)
        env = private / "container.env"
        env.write_text("MARIADB_ROOT_PASSWORD=" + secrets.token_urlsafe(32) + "\n")
        reader_password = secrets.token_urlsafe(32)
        started = False
        try:
            command(["docker", "run", "--detach", "--rm", "--name", name,
                "--label", "com.sqleo.integration-test=true", "--memory", "512m", "--cpus", "1",
                "--tmpfs", "/var/lib/mysql:rw,size=256m", "--env-file", str(env),
                "--publish", "127.0.0.1::3306", IMAGE, "--skip-log-bin"], stdout=subprocess.DEVNULL)
            started = True
            for attempt in range(60):
                ready = subprocess.run(["docker", "exec", name, "healthcheck.sh", "--connect", "--innodb_initialized"],
                    stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
                if ready.returncode == 0:
                    break
                time.sleep(1)
            else:
                raise RuntimeError("Disposable MariaDB did not become ready in 60 seconds.")
            sql = (ROOT / "test/resources/integration/mariadb-fixture.sql").read_text()
            sql += "\nCREATE USER 'sqleo_reader'@'%' IDENTIFIED BY '" + reader_password + "';\n"
            for schema in ("sqleo_it_alpha", "sqleo_it_beta"):
                sql += "GRANT SELECT ON " + schema + ".* TO 'sqleo_reader'@'%';\n"
            # Provisioning affects only the newly created disposable server.
            command(["docker", "exec", "-i", name, "sh", "-c",
                'MYSQL_PWD="$MARIADB_ROOT_PASSWORD" exec mariadb -uroot --batch'], input=sql,
                stdout=subprocess.DEVNULL)
            binding = subprocess.check_output(["docker", "port", name, "3306/tcp"], text=True).strip()
            if not binding.startswith("127.0.0.1:"):
                raise RuntimeError("Unexpected database port binding")
            properties = private / "connection.properties"
            properties.write_text("host=127.0.0.1\nport=" + binding.rsplit(":", 1)[1]
                + "\nuser=sqleo_reader\npassword=" + reader_password + "\n")
            classpath = os.pathsep.join(str(ROOT / p) for p in ("build/classes", "build/test-classes", "lib/*"))
            for options in ("", "?useCatalogTerm=schema"):
                command([java, "-Djava.awt.headless=true", "-XX:-UsePerfData", "-cp", classpath,
                    "com.sqleo.integration.MariaDbIntegration", str(properties), "org.mariadb.jdbc.Driver", options])
        finally:
            if started:
                subprocess.run(["docker", "rm", "--force", name], check=False,
                    stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    print("MariaDB integration passed; temporary container, data and credentials removed.")


if __name__ == "__main__":
    main()
