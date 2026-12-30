#!/usr/bin/env python3
"""The defaults the FEXCore preset editor shows must be FEXCore's own: a new custom preset sends every one of them.

FEX's values are those of Config.json.in of the bundled version (FEX-2611, FEXCore/Source/Interface/Config)."""
import json
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
BUNDLED = '2611'
FEX_DEFAULTS = {
    'FEX_TSOENABLED': '1', 'FEX_VECTORTSOENABLED': '0', 'FEX_HALFBARRIERTSOENABLED': '1',
    'FEX_MEMCPYSETTSOENABLED': '0', 'FEX_X87REDUCEDPRECISION': '0', 'FEX_MULTIBLOCK': '1', 'FEX_MAXINST': '5000',
    'FEX_HOSTFEATURES': 'off', 'FEX_SMALLTSCSCALE': '1', 'FEX_SMCCHECKS': 'mtrack', 'FEX_VOLATILEMETADATA': '1',
    'FEX_MONOHACKS': '1', 'FEX_HIDEHYPERVISORBIT': '0', 'FEX_DISABLEL2CACHE': '1', 'FEX_DYNAMICL1CACHE': '1',
}


class FexEnvDefaultsTest(unittest.TestCase):
    def test_bundled_version_is_the_one_checked(self):
        java = (ROOT / 'app/src/main/java/com/winlator/cmod/core/DefaultVersion.java').read_text()
        self.assertIn('FEXCORE = "%s"' % BUNDLED, java, 'new FEXCore: compare FEX_DEFAULTS with its Config.json.in')

    def test_editor_defaults_are_fex_defaults(self):
        variables = json.loads((ROOT / 'app/src/main/assets/fexcore_env_vars.json').read_text())
        self.assertEqual(FEX_DEFAULTS, {v['name']: v['defaultValue'] for v in variables})
        for v in variables:
            if not v.get('editText'):
                self.assertIn(v['defaultValue'], v['values'] + ['off'], v['name'])


if __name__ == '__main__':
    unittest.main()
