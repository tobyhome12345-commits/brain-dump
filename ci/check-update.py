"""Checks that nothing from version 1.0 was lost when the new version was installed on top."""
import json, sys

data = json.load(open(sys.argv[1]))
print(json.dumps(data, indent=1))
saved = {item["id"]: item for item in data["saved"]}
assert list(saved) == ["a", "b", "c", "d", "e"]
assert saved["a"]["text"] == "Dentist" and saved["a"]["date"] and saved["a"]["time"] == {"hour": 6, "minute": 30, "sure": False}
assert saved["b"]["done"] and saved["b"]["text"] == "Buy milk"
assert saved["c"]["text"] == "Comic about a hamster"
assert saved["d"]["text"] == "Moved to tomorrow" and "date" not in saved["d"]
assert saved["e"]["text"] == "My birthdays" and saved["e"]["repeat"]["every"] == "YEAR" and saved["e"]["date"]
assert not any("list" in item or "category" in item for item in data["saved"]), "there is no AI here, so nothing can have a list yet"
assert data["draft"] == "half a thought" and data["originals"][0]["id"] == "o1"
print("UPDATE OK: everything from version 1.0 is still there")
