import importlib.util
import json
import tempfile
import unittest
from pathlib import Path

MODULE_PATH = Path(__file__).with_name("check_version.py")
SPEC = importlib.util.spec_from_file_location("check_version", MODULE_PATH)
check_version = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(check_version)


class CheckVersionTests(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.root = Path(self.directory.name)
        (self.root / "apps" / "frontend").mkdir(parents=True)
        (self.root / "apps" / "android" / "app").mkdir(parents=True)

    def tearDown(self):
        self.directory.cleanup()

    def write(
        self,
        version="0.4.0",
        compose="0.4.0",
        frontend="0.4.0",
        env="0.4.0",
        android="0.4.0",
        android_code="23",
    ):
        (self.root / "VERSION").write_text(f"{version}\n", encoding="utf-8")
        compose_values = [compose, compose] if isinstance(compose, str) else list(compose)
        compose_text = "".join(
            f"      SPENDY_VERSION: ${{SPENDY_VERSION:-{value}}}\n"
            for value in compose_values
        )
        (self.root / "compose.yaml").write_text(compose_text, encoding="utf-8")
        (self.root / ".env.example").write_text(
            f"SPENDY_VERSION={env}\n", encoding="utf-8"
        )
        (self.root / "apps" / "frontend" / "package.json").write_text(
            json.dumps({"version": frontend}), encoding="utf-8"
        )
        (self.root / "apps" / "frontend" / "package-lock.json").write_text(
            json.dumps({"version": frontend, "packages": {"": {"version": frontend}}}),
            encoding="utf-8",
        )
        (self.root / "apps" / "android" / "app" / "build.gradle.kts").write_text(
            "android {\n"
            "    defaultConfig {\n"
            f"        versionCode = {android_code}\n"
            f'        versionName = "{android}"\n'
            "    }\n"
            "}\n",
            encoding="utf-8",
        )

    def test_all_versions_match(self):
        self.write()
        self.assertEqual(check_version.check(self.root), [])

    def test_reports_each_divergent_version(self):
        self.write(compose="0.3.0", frontend="0.3.0", env="0.3.0")
        problems = check_version.check(self.root)
        self.assertEqual(len(problems), 6)
        self.assertTrue(all("atteso 0.4.0" in problem for problem in problems))

    def test_second_compose_occurrence_divergent(self):
        self.write(compose=["0.4.0", "0.3.0"])
        problems = check_version.check(self.root)
        self.assertEqual(len(problems), 1)
        self.assertIn("compose.yaml (SPENDY_VERSION #2)", problems[0])
        self.assertIn("0.3.0 (atteso 0.4.0)", problems[0])

    def test_android_version_name_divergent(self):
        self.write(android="0.3.9")
        problems = check_version.check(self.root)
        self.assertEqual(len(problems), 1)
        self.assertIn("apps/android/app/build.gradle.kts", problems[0])
        self.assertIn("0.3.9 (atteso 0.4.0)", problems[0])

    def test_android_missing_version_name(self):
        self.write()
        path = self.root / "apps" / "android" / "app" / "build.gradle.kts"
        path.write_text("android {\n    defaultConfig {\n        versionCode = 23\n    }\n}\n", encoding="utf-8")
        problems = check_version.check(self.root)
        self.assertEqual(len(problems), 1)
        self.assertIn(
            "apps/android/app/build.gradle.kts: versione non trovata", problems[0]
        )

    def test_android_invalid_version_code(self):
        self.write(android_code="0")
        problems = check_version.check(self.root)
        self.assertEqual(len(problems), 1)
        self.assertIn("versionCode non trovato o non valido", problems[0])

    def test_android_missing_version_code(self):
        self.write()
        path = self.root / "apps" / "android" / "app" / "build.gradle.kts"
        path.write_text(
            'android {\n    defaultConfig {\n        versionName = "0.4.0"\n    }\n}\n',
            encoding="utf-8",
        )
        problems = check_version.check(self.root)
        self.assertEqual(len(problems), 1)
        self.assertIn("versionCode non trovato o non valido", problems[0])

    def test_missing_android_build_file(self):
        self.write()
        (self.root / "apps" / "android" / "app" / "build.gradle.kts").unlink()
        problems = check_version.check(self.root)
        self.assertEqual(len(problems), 1)
        self.assertIn("Impossibile leggere le versioni dichiarate", problems[0])

    def test_missing_declared_file(self):
        self.write()
        (self.root / "compose.yaml").unlink()
        problems = check_version.check(self.root)
        self.assertEqual(len(problems), 1)
        self.assertIn("Impossibile leggere le versioni dichiarate", problems[0])

    def test_malformed_package_json(self):
        self.write()
        (self.root / "apps" / "frontend" / "package.json").write_text(
            "{non-json", encoding="utf-8"
        )
        problems = check_version.check(self.root)
        self.assertEqual(len(problems), 1)
        self.assertIn("Impossibile leggere le versioni dichiarate", problems[0])

    def test_package_json_with_wrong_type(self):
        self.write()
        (self.root / "apps" / "frontend" / "package.json").write_text(
            "[]", encoding="utf-8"
        )
        problems = check_version.check(self.root)
        self.assertEqual(len(problems), 1)
        self.assertIn("Impossibile leggere le versioni dichiarate", problems[0])

    def test_empty_env_version(self):
        self.write(env="")
        problems = check_version.check(self.root)
        self.assertEqual(len(problems), 1)
        self.assertIn(".env.example: versione non trovata", problems[0])

    def test_invalid_version_file(self):
        self.write(version="0.4")
        problems = check_version.check(self.root)
        self.assertIn("VERSION non è una versione x.y.z valida", problems[0])

    def test_missing_version_file(self):
        problems = check_version.check(self.root)
        self.assertEqual(len(problems), 1)
        self.assertIn("Impossibile leggere VERSION", problems[0])


if __name__ == "__main__":
    unittest.main()
