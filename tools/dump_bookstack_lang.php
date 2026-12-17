<?php
// Flattens BookStack's lang/<code>/*.php into one JSON file per language (file.key.sub => text).
// Run inside a BookStack checkout: php dump_bookstack_lang.php <bookstack>/lang <out dir>
[$_, $langDir, $out] = $argv;
@mkdir($out, 0777, true);
foreach (glob("$langDir/*", GLOB_ONLYDIR) as $dir) {
    $flat = [];
    foreach (glob("$dir/*.php") as $file) {
        $walk = function ($prefix, $value) use (&$walk, &$flat) {
            if (is_array($value)) {
                foreach ($value as $k => $v) $walk("$prefix.$k", $v);
            } else {
                $flat[$prefix] = $value;
            }
        };
        $walk(basename($file, '.php'), include $file);
    }
    file_put_contents("$out/" . basename($dir) . ".json", json_encode($flat, JSON_UNESCAPED_UNICODE | JSON_PRETTY_PRINT));
}
