import unittest

from release_version import next_version


class ReleaseVersionTest(unittest.TestCase):
    def test_first_release_keeps_configured_version(self):
        for version in ["1.5.0-preview.2", "1.5.0", "1.5.7"]:
            self.assertEqual(version, next_version(version, ["v1.3.6", "v1.5.0-preview.1"]))

    def test_increment_preview_numerically(self):
        tags = ["v1.5.0-preview.10", "v1.5.0-preview.9", "v1.5.1-preview.20"]
        self.assertEqual("1.5.0-preview.11", next_version("1.5.0-preview.2", tags))

    def test_stable_series_ignores_other_minor_and_prerelease_tags(self):
        tags = ["v1.5.2", "1.5.4", "v1.5.3-preview.1", "v1.4.30", "v1.5.3-test"]
        self.assertEqual("1.5.3", next_version("1.5.0", tags))

    def test_do_not_reopen_a_finished_preview(self):
        with self.assertRaises(ValueError):
            next_version("1.5.0-preview.2", ["v1.5.0"])

    def test_reject_unrecognized_versions(self):
        for version in ["", "1.5", "1.5.01", "1.5.0-beta", "1.5.0-preview.2\nfoo=bar"]:
            with self.assertRaises(ValueError):
                next_version(version, [])
