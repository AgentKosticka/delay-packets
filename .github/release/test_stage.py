import tempfile
import unittest
import warnings
import zipfile
from pathlib import Path

from stage import Failure, compare


class ReleasePayloadTest(unittest.TestCase):
    def write(self, dest, entries, compress=zipfile.ZIP_STORED):
        with zipfile.ZipFile(dest, "w", compression=compress) as jar:
            for name, data in entries:
                jar.writestr(name, data)

    def test_compression_and_order_do_not_change_payload(self):
        with tempfile.TemporaryDirectory() as d:
            a, b = Path(d, "release.jar"), Path(d, "built.jar")
            entries = [("META-INF/MANIFEST.MF", b"v1"), ("Example.class", b"abc" * 100)]
            self.write(a, entries)
            self.write(b, reversed(entries), zipfile.ZIP_DEFLATED)
            self.assertNotEqual(a.read_bytes(), b.read_bytes())
            compare(a, b)

    def test_manifest_extra_files_and_duplicate_entries_are_rejected(self):
        with tempfile.TemporaryDirectory() as d:
            a, b = Path(d, "release.jar"), Path(d, "built.jar")
            entries = [("META-INF/MANIFEST.MF", b"v1"), ("Example.class", b"abc")]
            self.write(a, entries)
            for changed in [[("META-INF/MANIFEST.MF", b"v2"), entries[1]],
                            entries + [("probe.class", b"")], entries + [entries[0]]]:
                with self.subTest(changed=changed), warnings.catch_warnings():
                    warnings.simplefilter("ignore", UserWarning)
                    self.write(b, changed)
                    with self.assertRaises(Failure):
                        compare(a, b)
