"""Writes the two files that tell Android what the assistant can have an app do.

    python app_functions.py <app>/src/pico/assistant.json <app>/src/pico/assets

assistant.json: {"category": ..., "functions": [{"name", "description", "parameters": [
    {"name", "description", "type": "text|whole|number|flag", "required": bool, "choices": [...]}]}]}
"""
import json, os, sys
from xml.sax.saxutils import escape

TYPES = {"flag": 1, "number": 4, "whole": 6, "text": 8}
OBJECT, REFERENCE = 3, 11
RESULT = "com.pico.assistant.agentservice.appfunctions.model.AppFunctionResult"


def tag(name, value, pad):
    return "%s<%s>%s</%s>\n" % (" " * pad, name, escape(str(value)), name)


def data_type(kind, pad, nullable, choices=()):
    out = " " * pad + "<dataTypeMetadata>\n"
    for c in choices:
        out += tag("enumValues", c, pad + 4)
    return (out + tag("id", "unused", pad + 4) + tag("isNullable", str(nullable).lower(), pad + 4)
            + tag("type", kind, pad + 4) + " " * pad + "</dataTypeMetadata>\n")


def main(source, assets):
    spec = json.load(open(source, encoding="utf-8"))
    head = '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n<appfunctions>\n'
    old, new = head, head
    for f in spec["functions"]:
        fid = "%s.assistant#%s" % (spec["category"], f["name"])
        schema = "%s.%s" % (spec["category"], f["name"])
        old += ("    <appfunction>\n" + tag("function_id", fid, 8) + tag("schema_category", spec["category"], 8)
                + tag("schema_name", schema, 8) + tag("schema_version", 1, 8)
                + tag("enabled_by_default", "true", 8) + "    </appfunction>\n")
        new += ("    <appfunction>\n" + tag("id", fid, 8) + tag("enabledByDefault", "true", 8)
                + tag("description", f["description"], 8))
        for p in f.get("parameters", []):
            required = p.get("required", False)
            new += ("        <parameters>\n" + data_type(TYPES[p["type"]], 12, not required, p.get("choices", ()))
                    + tag("id", "unused", 12) + tag("isRequired", str(required).lower(), 12)
                    + tag("name", p["name"], 12) + tag("description", p["description"], 12)
                    + "        </parameters>\n")
        new += ("        <response>\n" + tag("id", "unused", 12) + "            <valueType>\n"
                + tag("dataTypeReference", RESULT, 16) + tag("id", "unused", 16) + tag("isNullable", "false", 16)
                + tag("type", REFERENCE, 16) + "            </valueType>\n" + "        </response>\n"
                + tag("schemaCategory", spec["category"], 8) + tag("schemaName", schema, 8)
                + tag("schemaVersion", 1, 8) + tag("functionId", fid, 8) + "    </appfunction>\n")
    new += ("    <AppFunctionComponentMetadataDocument>\n        <dataTypes>\n            <dataTypeMetadata>\n"
            + tag("id", "unused", 16) + tag("isNullable", "true", 16) + tag("objectQualifiedName", RESULT, 16))
    fields = (("success", 1), ("code", 7), ("message", 8), ("extra", 8))
    for name, kind in fields:
        new += ("                <properties>\n" + data_type(kind, 20, False) + tag("id", "unused", 20)
                + tag("name", name, 20) + "                </properties>\n")
    for name, _ in fields:
        new += tag("required", name, 16)
    new += (tag("type", OBJECT, 16) + "            </dataTypeMetadata>\n" + tag("id", "unused", 12)
            + tag("name", RESULT, 12) + "        </dataTypes>\n" + tag("id", "unused", 8)
            + "    </AppFunctionComponentMetadataDocument>\n")
    os.makedirs(assets, exist_ok=True)
    for name, text in (("app_functions.xml", old), ("app_functions_v2.xml", new)):
        with open(os.path.join(assets, name), "w", encoding="utf-8", newline="\n") as out:
            out.write(text + "</appfunctions>\n")
    print(len(spec["functions"]), "functions")


main(*sys.argv[1:])
