# Speaks lines.json with the voice built into Windows, into work/voice/<id>.wav.
# To use your own narration instead, save one file per line there as <id>.wav or <id>.mp3.
param([string]$Voice = 'Microsoft Zira Desktop', [int]$Rate = 1)
Add-Type -AssemblyName System.Speech
$dir = Join-Path $PSScriptRoot 'work\voice'
New-Item -ItemType Directory -Force $dir | Out-Null
$lines = Get-Content (Join-Path $PSScriptRoot 'lines.json') -Raw -Encoding UTF8 | ConvertFrom-Json
$tts = New-Object System.Speech.Synthesis.SpeechSynthesizer
$tts.SelectVoice($Voice)
$tts.Rate = $Rate
foreach ($line in $lines) {
  $say = if ($line.say) { $line.say } else { $line.text }
  $tts.SetOutputToWaveFile((Join-Path $dir "$($line.id).wav"))
  $tts.Speak($say)
}
$tts.Dispose()
