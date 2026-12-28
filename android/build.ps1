param([string]$Sdk='D:\agent\bin\localzh\android-sdk', [string]$Vendor="$PSScriptRoot/../vendor",
      [string]$SigningDir="$env:LOCALAPPDATA\DotAbyssPlayer\Signing", [switch]$Release)
$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
Push-Location $PSScriptRoot
try {
    $bt="$Sdk\build-tools\36.0.0"
    $platform="$Sdk\platforms\android-37.0\android.jar"
    $deps=@(
        @('adb.aar','E6FCB495A20A507CA4A125AFC9C554E838A84B3A15FBCC29F7DEAFD0F88BBB58','https://jitpack.io/com/github/MuntashirAkon/libadb-android/3.1.1/libadb-android-3.1.1.aar'),
        @('spake.aar','8798FB6C04B5D53A6307ED9481E9AFE563227ABD4E8B9E917C8514FA850071BB','https://jitpack.io/com/github/MuntashirAkon/spake2-java/spake2-android/2.2.1/spake2-android-2.2.1.aar'),
        @('tls.aar','551AE4E301C571760D1791E647DB6ED1DCB10D34DCAE7AA12B67F220F2CE98D1','https://repo.maven.apache.org/maven2/org/conscrypt/conscrypt-android/2.5.3/conscrypt-android-2.5.3.aar'),
        @('bc.jar','0EF9C4D9536719AAA1C92A7C694D87981FA9D4D64DD9479CC322A08AEBBC651E','https://repo.maven.apache.org/maven2/org/bouncycastle/bcprov-jdk15to18/1.81/bcprov-jdk15to18-1.81.jar')
    )
    New-Item -Force -ItemType Directory out/deps,out/tmp | Out-Null
    $libs=foreach($dep in $deps){
        $file="out/deps/"+$dep[0]
        if(!(Test-Path $file)){curl.exe -fsSL $dep[2] -o $file}
        if((Get-FileHash $file).Hash -ne $dep[1]){throw "Bad dependency $file"}
        if($file.EndsWith('.jar')){$file;continue}
        tar -xf $file -C out/tmp classes.jar
        $jar=$file.Replace('.aar','.jar')
        Move-Item out/tmp/classes.jar $jar -Force
        if($dep[0] -ne 'adb.aar'){tar -xf $file -C out/tmp jni/arm64-v8a}
        $jar
    }
    Move-Item out/tmp/jni out/tmp/lib
    Copy-Item -Recurse web out/tmp/assets
    $library=Join-Path (Split-Path -Parent (Resolve-Path $Vendor).Path) 'library.json'
    if(Test-Path $library){
        $index=Get-Content -Raw -Encoding utf8 $library | ConvertFrom-Json -AsHashtable
        $names=$index.characterNames
        if($index.speakerNames){$index.speakerNames | ConvertTo-Json -Compress | Set-Content -Encoding utf8NoBOM out/tmp/assets/speakers.json}
        if($names){$names | ConvertTo-Json -Depth 5 -Compress | Set-Content -Encoding utf8NoBOM out/tmp/assets/characters.json}
    }
    foreach($js in 'pixi.min.js','live2dcubismcore.min.js','cubism4.min.js'){
        Copy-Item "$Vendor/$js" out/tmp/assets/
    }
    Copy-Item ../THIRD_PARTY.md out/tmp/assets/
    ./native.ps1 $Sdk
    $src=(Get-ChildItem src/*.java).FullName
    javac -encoding UTF-8 --release 11 -classpath "$platform;$($libs -join ';')" -d out/tmp $src
    jar cf out/tmp/app.jar -C out/tmp org
    & "$bt\d8.bat" --lib $platform --min-api 29 --output out/tmp out/tmp/app.jar @libs
    Copy-Item -Recurse res out/tmp/res
    $gameRoot=Split-Path -Parent (Resolve-Path $Vendor).Path
    $portrait=Join-Path $gameRoot 'data/chara/111901000g'
    $runtime=Join-Path $gameRoot 'tools/runtime/python.exe'
    if((Test-Path "$portrait/Body.png") -and (Test-Path $runtime)){
        & $runtime -B launcher.py $portrait out/tmp/res/drawable-nodpi
    }
    & "$bt\aapt2.exe" compile --dir out/tmp/res -o out/tmp/resources.zip
    & "$bt\aapt2.exe" link out/tmp/resources.zip -A out/tmp/assets -I $platform --manifest AndroidManifest.xml -o out/tmp/base.apk
    jar uf out/tmp/base.apk -C out/tmp lib
    foreach($dex in Get-ChildItem out/tmp/classes*.dex){jar uf out/tmp/base.apk -C out/tmp $dex.Name}
    & "$bt\zipalign.exe" -f 4 out/tmp/base.apk out/tmp/aligned.apk
    if($Release -or (Test-Path -LiteralPath $SigningDir)){
        $secret=Get-Content -LiteralPath "$SigningDir/password.dpapi" | ConvertTo-SecureString
        try{
            $env:DOTABYSS_SIGN_PASS=[System.Net.NetworkCredential]::new('', $secret).Password
            & "$bt\apksigner.bat" sign --v1-signing-enabled false --v2-signing-enabled false --v4-signing-enabled false --rotation-min-sdk-version 28 --lineage "$SigningDir/lineage.bin" --ks "$SigningDir/release.p12" --ks-pass env:DOTABYSS_SIGN_PASS --out out/tmp/test.apk out/tmp/aligned.apk
        }finally{
            $env:DOTABYSS_SIGN_PASS=$null
            $secret.Dispose()
        }
    }else{
        $key='out/local-test.jks'
        if(!(Test-Path $key)){
            keytool -genkeypair -keystore $key -alias local -storepass android -keypass android -dname 'CN=DotAbyss Local Test' -keyalg RSA -keysize 3072 -validity 10000
        }
        & "$bt\apksigner.bat" sign --ks $key --ks-pass pass:android --out out/tmp/test.apk out/tmp/aligned.apk
    }
    & "$bt\apksigner.bat" verify out/tmp/test.apk
    if(Test-Path out/DotAbyss.apk){Copy-Item out/DotAbyss.apk out/previous.apk -Force}
    Move-Item out/tmp/test.apk out/DotAbyss.apk -Force
    (Get-FileHash out/DotAbyss.apk).Hash
}finally{
    $tempPath=Join-Path $PSScriptRoot 'out\tmp'
    if((Test-Path $tempPath) -and ((Resolve-Path $tempPath).Path -eq $tempPath)){Remove-Item -LiteralPath $tempPath -Recurse -Force}
    Pop-Location
}
