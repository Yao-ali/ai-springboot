[CmdletBinding()]
param(
    [Parameter(Mandatory)][string] $Library,
    [Parameter(Mandatory, Position=0)][string] $InputPath,
    [Parameter(Mandatory, Position=1)][string] $OutputPath
)

$ErrorActionPreference = 'Stop'
$libraryPath = (Resolve-Path -LiteralPath $Library).Path
$payload = [IO.File]::ReadAllBytes($InputPath)
if ($payload.Length -eq 0 -or $payload.Length -gt 65536) { throw 'Unexpected MTEF length.' }

Add-Type -TypeDefinition @"
using System;
using System.Runtime.InteropServices;
using System.Text;

public static class KnowledgeMathTypeSdk {
    private const short LocalBuffer = -3;
    private const short MtefFormat = 4;
    private const short TextFormat = 7;

    public static void Load(string path) {
        var library = NativeLibrary.Load(path);
        NativeLibrary.SetDllImportResolver(typeof(KnowledgeMathTypeSdk).Assembly,
            (name, _, __) => name == "MT6.dll" ? library : IntPtr.Zero);
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct Dimensions { public int Baseline, Left, Top, Right, Bottom; }

    [DllImport("MT6.dll")] public static extern int MTAPIConnect(short start, short timeout);
    [DllImport("MT6.dll")] public static extern int MTAPIDisconnect();
    [DllImport("MT6.dll")] private static extern int MTXFormReset();
    [DllImport("MT6.dll", CharSet = CharSet.Ansi)]
    private static extern int MTXFormSetTranslator(ushort options, string name);
    [DllImport("MT6.dll", CharSet = CharSet.Ansi)]
    private static extern int MTXFormEqn(short source, short sourceFormat, byte[] data, int length,
        short dest, short destFormat, StringBuilder output, int capacity, string destPath, ref Dimensions dimensions);

    public static string Translate(byte[] payload, string translator) {
        if (MTXFormReset() != 0 || MTXFormSetTranslator(0, translator) != 0)
            throw new InvalidOperationException("MathType translator unavailable.");
        var buffer = new StringBuilder(8192);
        var dimensions = new Dimensions();
        int status = MTXFormEqn(LocalBuffer, MtefFormat, payload, payload.Length, LocalBuffer, TextFormat,
            buffer, buffer.Capacity, "", ref dimensions);
        if (status != 0 || buffer.Length == 0)
            throw new InvalidOperationException("MathType conversion failed: " + status);
        return buffer.ToString().Trim();
    }
}
"@

function Read-MathText([Xml.XmlNode] $Node) {
    $parts = @($Node.ChildNodes | Where-Object NodeType -eq Element | ForEach-Object { Read-MathText $_ })
    switch ($Node.LocalName) {
        'mfrac' { return "($($parts[0]))/($($parts[1]))" }
        'msup' { return "$($parts[0])^($($parts[1]))" }
        'msub' { return "$($parts[0])_($($parts[1]))" }
        'msubsup' { return "$($parts[0])_($($parts[1]))^($($parts[2]))" }
        'msqrt' { return "√($($parts -join ''))" }
        'mroot' { return "root($($parts[1]), $($parts[0]))" }
        'mover' { return "overscript($($parts[0]), $($parts[1]))" }
        'munder' { return "underscript($($parts[0]), $($parts[1]))" }
        'munderover' { return "underover($($parts[0]), $($parts[1]), $($parts[2]))" }
        'mfenced' {
            $open = if ($Node.HasAttribute('open')) { $Node.GetAttribute('open') } else { '(' }
            $close = if ($Node.HasAttribute('close')) { $Node.GetAttribute('close') } else { ')' }
            $separator = if ($Node.HasAttribute('separators')) { $Node.GetAttribute('separators') } else { ',' }
            if ($separator.Length -gt 1) { throw 'Multiple MathML separators.' }
            return "$open$($parts -join $separator)$close"
        }
        'semantics' { return $parts[0] }
        'mi' { return $Node.InnerText }
        'mn' { return $Node.InnerText }
        'mo' { return $Node.InnerText }
        'mtext' { return $Node.InnerText }
        { $_ -in 'math', 'mrow', 'mstyle', 'mpadded' } { return ($parts -join '') }
        { $_ -in 'annotation', 'annotation-xml', 'mspace', 'mphantom' } { return '' }
        default { throw 'MathML structure has no linear text mapping.' }
    }
}

[KnowledgeMathTypeSdk]::Load($libraryPath)
$status = [KnowledgeMathTypeSdk]::MTAPIConnect(0, 5)
if ($status -lt 0) { throw "MathType API unavailable: $status" }
try {
    $latex = [KnowledgeMathTypeSdk]::Translate($payload, 'LaTeX.tdl')
    if (($latex.StartsWith('\[') -and $latex.EndsWith('\]')) -or
        ($latex.StartsWith('\(') -and $latex.EndsWith('\)'))) {
        $latex = $latex.Substring(2, $latex.Length - 4).Trim()
    } elseif ($latex.StartsWith('$') -and $latex.EndsWith('$')) {
        $latex = $latex.Trim('$').Trim()
    }
    if ([string]::IsNullOrWhiteSpace($latex)) { throw 'Translator returned empty LaTeX.' }
    $mathml = [KnowledgeMathTypeSdk]::Translate($payload, 'MathML3 (namespace attr).tdl')
    $settings = [Xml.XmlReaderSettings]::new()
    $settings.DtdProcessing = [Xml.DtdProcessing]::Prohibit
    $settings.XmlResolver = $null
    $reader = [Xml.XmlReader]::Create([IO.StringReader]::new($mathml), $settings)
    try {
        $xml = [Xml.XmlDocument]::new()
        $xml.Load($reader)
    } finally {
        $reader.Dispose()
    }
    if ($xml.DocumentElement.LocalName -ne 'math') { throw 'Translator did not return MathML.' }
    try { $text = Read-MathText $xml.DocumentElement } catch { $text = $latex }
    if ([string]::IsNullOrWhiteSpace($text)) { $text = $latex }
    $result = @{ text = $text; latex = $latex; mathml = $mathml } | ConvertTo-Json -Compress
    [IO.File]::WriteAllText($OutputPath, $result, [Text.UTF8Encoding]::new($false))
} finally {
    [void][KnowledgeMathTypeSdk]::MTAPIDisconnect()
}
