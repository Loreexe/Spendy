import copy
import importlib.util
import json
import os
import tarfile
import tempfile
import time
import unittest
from datetime import datetime, timezone
from pathlib import Path

MODULE_PATH = Path(__file__).with_name("backup_global.py")
SPEC = importlib.util.spec_from_file_location("backup_global", MODULE_PATH)
backup_global = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(backup_global)


class BucketNameTests(unittest.TestCase):
    def test_bucket_names(self):
        moment = datetime(2026, 11, 4, 12, 0, tzinfo=timezone.utc)
        self.assertEqual(
            backup_global.bucket_name(moment, "daily"), "spendy-2026-11-04.tar.age"
        )
        self.assertEqual(
            backup_global.bucket_name(moment, "weekly"), "spendy-2026-W45.tar.age"
        )
        self.assertEqual(
            backup_global.bucket_name(moment, "monthly"), "spendy-2026-11.tar.age"
        )


class RetentionTests(unittest.TestCase):
    def test_prune_local_keeps_newest_by_name(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory)
            for day in range(1, 6):
                (path / f"spendy-2026-11-{day:02d}.tar.age").write_text("x")
            removed = backup_global.prune_local(path, 3)
            remaining = sorted(item.name for item in path.glob("*.tar.age"))
            self.assertEqual(len(removed), 2)
            self.assertEqual(
                remaining,
                [
                    "spendy-2026-11-03.tar.age",
                    "spendy-2026-11-04.tar.age",
                    "spendy-2026-11-05.tar.age",
                ],
            )

    def test_prune_incremental_removes_old_files(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory)
            old = path / "spendy-old.tar.age"
            new = path / "spendy-new.tar.age"
            old.write_text("old")
            new.write_text("new")
            old_time = time.time() - 49 * 3600
            os.utime(old, (old_time, old_time))
            removed = backup_global.prune_incremental(path, 48)
            self.assertEqual(removed, [old])
            self.assertFalse(old.exists())
            self.assertTrue(new.exists())


class LatestBackupTests(unittest.TestCase):
    def test_latest_backup_searches_all_buckets(self):
        with tempfile.TemporaryDirectory() as directory:
            original = backup_global.BACKUP_DIR
            try:
                backup_global.BACKUP_DIR = Path(directory)
                for bucket in ("incremental", "daily", "weekly", "monthly"):
                    (Path(directory) / bucket).mkdir()
                old = Path(directory) / "daily" / "spendy-old.tar.age"
                new = Path(directory) / "weekly" / "spendy-new.tar.age"
                old.write_text("old")
                new.write_text("new")
                old_time = time.time() - 3600
                os.utime(old, (old_time, old_time))
                self.assertEqual(backup_global.latest_backup(), new)
            finally:
                backup_global.BACKUP_DIR = original


class StatusTests(unittest.TestCase):
    def test_write_and_read_status(self):
        with tempfile.TemporaryDirectory() as directory:
            original = backup_global.STATUS_FILE
            try:
                backup_global.STATUS_FILE = Path(directory) / "status.json"
                backup_global.write_status(
                    last_run="2026-11-04T12:00:00+00:00",
                    status="ok",
                    restore_test={"status": "ok"},
                )
                status = backup_global.read_status()
                self.assertEqual(status["status"], "ok")
                self.assertEqual(status["restore_test"]["status"], "ok")
                self.assertEqual(oct(backup_global.STATUS_FILE.stat().st_mode & 0o777), "0o644")
                self.assertEqual(json.loads(backup_global.STATUS_FILE.read_text())["status"], "ok")
            finally:
                backup_global.STATUS_FILE = original


class ExtraPathsTests(unittest.TestCase):
    def test_parse_extra_paths_normalizes_and_deduplicates(self):
        paths = backup_global.parse_extra_paths(
            "/var/lib/npm-data,\n /etc/spendy-backup ,/var/lib/npm-data"
        )
        self.assertEqual(
            [str(path) for path in paths],
            ["/var/lib/npm-data", "/etc/spendy-backup"],
        )

    def test_parse_extra_paths_rejects_relative_and_root(self):
        with self.assertRaises(RuntimeError):
            backup_global.parse_extra_paths("data/npm")
        with self.assertRaises(RuntimeError):
            backup_global.parse_extra_paths("/")

    def test_config_archive_includes_extras(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory) / "root"
            extra = Path(directory) / "npm-data"
            root.mkdir()
            extra.mkdir()
            (extra / "database.sqlite").write_text("dati")
            for name in (".env", "compose.yaml", "VERSION"):
                (root / name).write_text(name)
            archive_path = Path(directory) / "config.tar.gz"
            backup_global.create_config_archive(
                archive_path, root, [extra]
            )
            import tarfile

            with tarfile.open(archive_path, "r:gz") as archive:
                names = archive.getnames()
            self.assertIn(".env", names)
            self.assertIn("compose.yaml", names)
            self.assertIn("extra/01-npm-data/database.sqlite", names)

    def test_config_archive_rejects_missing_extra(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory) / "root"
            root.mkdir()
            for name in (".env", "compose.yaml", "VERSION"):
                (root / name).write_text(name)
            with self.assertRaises(RuntimeError):
                backup_global.create_config_archive(
                    Path(directory) / "config.tar.gz",
                    root,
                    [Path(directory) / "assente"],
                )


class BundleVerificationTests(unittest.TestCase):
    @staticmethod
    def make_bundle(
        directory: Path,
        *,
        db_content: bytes = b"dump-bytes",
        config_content: bytes = b"config-bytes",
        actual_db: bytes | None = None,
        actual_config: bytes | None = None,
        manifest_override=None,
        manifest_text: str | None = None,
        omit: tuple[str, ...] = (),
    ) -> Path:
        source = directory / "bundle-src"
        source.mkdir(parents=True, exist_ok=True)
        (source / "db.dump").write_bytes(db_content)
        (source / "config.tar.gz").write_bytes(config_content)
        manifest = backup_global.build_manifest(source, [])
        if manifest_override is not None:
            manifest = manifest_override(copy.deepcopy(manifest))
        manifest_path = source / "manifest.json"
        if manifest_text is None:
            manifest_path.write_text(json.dumps(manifest), encoding="utf-8")
        else:
            manifest_path.write_text(manifest_text, encoding="utf-8")
        (source / "db.dump").write_bytes(
            db_content if actual_db is None else actual_db
        )
        (source / "config.tar.gz").write_bytes(
            config_content if actual_config is None else actual_config
        )
        bundle = directory / "bundle.tar.gz"
        with tarfile.open(bundle, "w:gz") as archive:
            for name in ("db.dump", "config.tar.gz", "manifest.json"):
                if name in omit:
                    continue
                archive.add(source / name, arcname=name)
        return bundle

    def test_valid_bundle_verifies_and_extracts(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            bundle = self.make_bundle(root)
            destination = root / "extracted"
            manifest = backup_global.extract_and_verify_bundle(bundle, destination)
            self.assertEqual(manifest["schema"], 1)
            self.assertEqual(
                manifest["sizes"]["db.dump"],
                len(b"dump-bytes"),
            )
            self.assertEqual((destination / "db.dump").read_bytes(), b"dump-bytes")
            self.assertEqual(
                (destination / "config.tar.gz").read_bytes(), b"config-bytes"
            )

    def test_altered_db_dump_fails_checksum(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            bundle = self.make_bundle(root, actual_db=b"dump-bytez")
            with self.assertRaisesRegex(RuntimeError, r"Checksum SHA-256 di db\.dump"):
                backup_global.extract_and_verify_bundle(bundle, root / "out")

    def test_altered_db_dump_fails_size(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            bundle = self.make_bundle(root, actual_db=b"short")
            with self.assertRaisesRegex(RuntimeError, r"Dimensione di db\.dump"):
                backup_global.extract_and_verify_bundle(bundle, root / "out")

    def test_missing_config_archive_fails(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            bundle = self.make_bundle(root, omit=("config.tar.gz",))
            with self.assertRaisesRegex(RuntimeError, r"non contiene config\.tar\.gz"):
                backup_global.extract_and_verify_bundle(bundle, root / "out")

    def test_altered_config_archive_fails_checksum(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            bundle = self.make_bundle(root, actual_config=b"config-bytez")
            with self.assertRaisesRegex(
                RuntimeError, r"Checksum SHA-256 di config\.tar\.gz"
            ):
                backup_global.extract_and_verify_bundle(bundle, root / "out")

    def test_legacy_manifest_without_sizes_is_accepted(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)

            def drop_sizes(manifest):
                manifest.pop("sizes", None)
                return manifest

            bundle = self.make_bundle(
                root, manifest_override=drop_sizes
            )
            manifest = backup_global.extract_and_verify_bundle(
                bundle, root / "out"
            )
            self.assertEqual(manifest["schema"], 1)
            self.assertNotIn("sizes", manifest)

    def test_missing_manifest_fails(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            bundle = self.make_bundle(root, omit=("manifest.json",))
            with self.assertRaisesRegex(RuntimeError, r"non contiene manifest\.json"):
                backup_global.extract_and_verify_bundle(bundle, root / "out")

    def test_invalid_manifest_fails(self):
        def set_schema(value):
            def mutate(manifest):
                manifest["schema"] = value
                return manifest

            return mutate

        def drop_key(key):
            def mutate(manifest):
                manifest.pop(key, None)
                return manifest

            return mutate

        def set_checksum(name, value):
            def mutate(manifest):
                manifest["files"][name] = value
                return manifest

            return mutate

        def set_size(name, value):
            def mutate(manifest):
                manifest["sizes"][name] = value
                return manifest

            return mutate

        def set_sizes_list(manifest):
            manifest["sizes"] = []
            return manifest

        cases = [
            ("json non valido", {"manifest_text": "{"}),
            ("manifest non oggetto", {"manifest_text": "[]"}),
            ("schema errato", {"manifest_override": set_schema(99)}),
            ("data mancante", {"manifest_override": drop_key("created_at")}),
            ("files mancante", {"manifest_override": drop_key("files")}),
            ("sizes non oggetto", {"manifest_override": set_sizes_list}),
            (
                "checksum mancante",
                {"manifest_override": set_checksum("db.dump", None)},
            ),
            (
                "checksum non valido",
                {"manifest_override": set_checksum("config.tar.gz", "abc")},
            ),
            (
                "dimensione mancante",
                {"manifest_override": set_size("config.tar.gz", None)},
            ),
            (
                "dimensione negativa",
                {"manifest_override": set_size("db.dump", -1)},
            ),
        ]
        for label, kwargs in cases:
            with self.subTest(case=label):
                with tempfile.TemporaryDirectory() as directory:
                    root = Path(directory)
                    bundle = self.make_bundle(root, **kwargs)
                    with self.assertRaises(RuntimeError):
                        backup_global.extract_and_verify_bundle(bundle, root / "out")


if __name__ == "__main__":
    unittest.main()
