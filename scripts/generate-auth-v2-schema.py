#!/usr/bin/env python3
"""Compile the reviewed v2 compositions into a closed wire schema; no remote refs."""
import hashlib
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
TEXT = {'brand', 'eyebrow', 'title', 'detail', 'label', 'placeholder', 'helper',
        'termsLabel', 'privacyLabel', 'text', 'message'}
definitions = {}


def schema_for(value, key=''):
    if isinstance(value, dict):
        schema = {'type': 'object', 'additionalProperties': False, 'required': list(value),
                  'properties': {k: schema_for(v, k) for k, v in value.items()}}
        if 'item' in value:
            digest = hashlib.sha256(json.dumps(schema, sort_keys=True).encode()).hexdigest()[:12]
            name = value['item'] + '_' + digest
            definitions[name] = schema
            return {'$ref': '#/$defs/' + name}
        return schema
    if isinstance(value, list):
        return {'type': 'array', 'minItems': len(value), 'maxItems': len(value),
                'prefixItems': [schema_for(v) for v in value], 'items': False}
    if key in TEXT:
        return {'type': 'string', 'minLength': 0 if key == 'helper' else 1, 'maxLength': 500}
    if key == 'requestId':
        return {'type': 'string', 'minLength': 1, 'maxLength': 80}
    return {'const': value}


alternatives = [schema_for(json.loads(p.read_text()))
                for p in sorted((ROOT / 'contracts/v2/fixtures').glob('auth-*.json'))]
schema = {'$schema': 'https://json-schema.org/draft/2020-12/schema',
          '$id': 'urn:scout:auth-screen:v2', 'oneOf': alternatives, '$defs': definitions}
(ROOT / 'contracts/v2/screen.schema.json').write_text(json.dumps(schema, indent=2) + '\n')
