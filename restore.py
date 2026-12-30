"""Rebuilds the folder tree: app__src__main__X becomes app/src/main/X."""
import os
import shutil

for name in os.listdir("."):
    if "__" in name and os.path.isfile(name):
        path = name.replace("__", "/")
        os.makedirs(os.path.dirname(path), exist_ok=True)
        shutil.move(name, path)
