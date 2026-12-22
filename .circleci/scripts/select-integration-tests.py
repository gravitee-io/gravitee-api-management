#!/usr/bin/env python3
"""Selects the integration tests a bump of bundled plugins needs.

Reads the compiled test classes with jdeps: a test uses a plugin when it reaches one of its classes, directly or
through the test classes it extends or calls, or through any other jar, the tests SDK or another plugin for
instance. Nothing is declared by hand.

A test whose classes name no plugin always runs: what it checks is not visible from its classes. The tests that read the
assembled distributions are among them.

When in doubt the whole suite is selected: a version that is not the one of a bundled plugin, a test jdeps knows
nothing about. A plugin no test uses is not a doubt.

usage: select-integration-tests.py --classpath <file> --output <file> <version property>...
Run from the integration tests module, once its test classes are compiled.
"""
import argparse
import collections
import glob
import os
import re
import subprocess
import sys
import xml.etree.ElementTree as ElementTree

TEST_CLASSES = "target/test-classes"
TEST_SOURCES = "src/test/java"
DEPENDENCY = re.compile(r"^\s+(\S+)\s+->\s+(\S+)\s+(.+?)\s*$")
GRAVITEE_GROUPS = re.compile(r"/(io/gravitee|com/graviteesource)/")
MAVEN = "{http://maven.apache.org/POM/4.0.0}"


def plugins_by_property(poms):
    """The bundled plugins, the artifacts of type zip, each version property governs."""
    plugins = collections.defaultdict(set)
    for pom in poms:
        for dependency in ElementTree.parse(pom).iter(f"{MAVEN}dependency"):
            version = re.fullmatch(r"\$\{(.+)}", (dependency.findtext(f"{MAVEN}version") or "").strip())
            if version and (dependency.findtext(f"{MAVEN}type") or "").strip() == "zip":
                plugins[version.group(1)].add(dependency.findtext(f"{MAVEN}artifactId").strip())
    return plugins


def artifact_id(jar):
    """~/.m2/repository/<group>/<artifactId>/<version>/<file>.jar"""
    return jar.split("/")[-3]


def class_dependencies(jdeps_output, artifacts):
    """Per top-level test class: the other test classes and the artifacts it references."""
    classes, jars = collections.defaultdict(set), collections.defaultdict(set)
    for line in jdeps_output.splitlines():
        match = DEPENDENCY.match(line)
        if not match:
            continue
        source, target, location = match.groups()
        source, target = source.split("$")[0], target.split("$")[0]
        if location == os.path.basename(TEST_CLASSES):
            classes[source].add(target)
        elif location in artifacts:
            jars[source].add(artifacts[location])
    return classes, jars


def jar_dependencies(jdeps_summary, artifacts):
    """Per artifact: the other artifacts it references."""
    dependencies = collections.defaultdict(set)
    for line in jdeps_summary.splitlines():
        source, _, target = (os.path.basename(part.strip()) for part in line.partition(" -> "))
        if source in artifacts and target in artifacts:
            dependencies[artifacts[source]].add(artifacts[target])
    return dependencies


def closure(starts, edges):
    seen, stack = set(), list(starts)
    while stack:
        node = stack.pop()
        if node not in seen:
            seen.add(node)
            stack.extend(edges.get(node, ()))
    return seen


def select(tests, properties, plugins, classes, jars, jar_edges):
    """The tests to run, and why."""
    unknown = sorted(property for property in properties if property not in plugins)
    if unknown:
        return tests, f"not the version of a bundled plugin: {', '.join(unknown)}"

    bumped = set().union(*(plugins[property] for property in properties))
    bundled = set().union(*plugins.values())
    selected = []
    for test in tests:
        referenced = set().union(*(jars.get(name, ()) for name in closure([test], classes)))
        if not referenced & bundled or closure(referenced, jar_edges) & bumped:
            selected.append(test)
    return selected, f"those of {', '.join(sorted(bumped))}, and those that name no plugin"


def jdeps(*arguments):
    java_home = os.environ.get("JAVA_HOME")
    command = os.path.join(java_home, "bin", "jdeps") if java_home else "jdeps"
    return subprocess.run(
        [command, "--multi-release", "base", "--ignore-missing-deps", *arguments], check=True, stdout=subprocess.PIPE, text=True
    ).stdout


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--classpath", required=True)
    parser.add_argument("--output", required=True)
    parser.add_argument("properties", nargs="+")
    arguments = parser.parse_args()

    with open(arguments.classpath) as file:
        classpath = file.read().strip()
    jars_on_classpath = [entry for entry in classpath.split(os.pathsep) if entry.endswith(".jar")]
    artifacts = {os.path.basename(jar): artifact_id(jar) for jar in jars_on_classpath}

    plugins = plugins_by_property(pom for pom in glob.glob("../**/pom.xml", recursive=True) if "/target/" not in pom)

    tests = sorted(
        os.path.relpath(path, TEST_SOURCES)[: -len(".java")].replace(os.sep, ".")
        for path in glob.glob(f"{TEST_SOURCES}/**/*Test.java", recursive=True)
    )
    # -filter:none: by default jdeps hides the references inside a package, a test to its superclass for one.
    classes, jars = class_dependencies(jdeps("-filter:none", "-verbose:class", "-cp", classpath, TEST_CLASSES), artifacts)
    # Only Gravitee jars can reference a plugin, and jdeps rejects some of the others.
    gravitee_jars = [jar for jar in jars_on_classpath if GRAVITEE_GROUPS.search(jar)]
    jar_edges = jar_dependencies(jdeps("-summary", "-cp", classpath, *gravitee_jars), artifacts)

    selected, reason = select(tests, arguments.properties, plugins, classes, jars, jar_edges)
    if not selected:
        sys.exit("No test class found: run this from the integration tests module.")
    print(f"{len(selected)} of {len(tests)} test classes: {reason}")
    with open(arguments.output, "w") as file:
        file.writelines(f"{test}\n" for test in selected)


if __name__ == "__main__":
    main()
