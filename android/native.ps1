param([string]$Sdk)
$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
function Source($name,$url,$hash,$dir){
    $archive="out/deps/$name.tar.gz"
    if(!(Test-Path $archive)){curl.exe -fsSL $url -o $archive}
    if((Get-FileHash $archive).Hash -ne $hash){throw "Bad archive $name"}
    if(!(Test-Path "out/deps/$dir")){tar -xzf $archive -C out/deps}
    return (Resolve-Path "out/deps/$dir").Path.Replace('\','/')
}
$rev='cd98dc3337de202a7bf641a3e6e718546f1ecb99'
$vgm=Source vgm "https://codeload.github.com/vgmstream/vgmstream/tar.gz/$rev" '1E5A5F064210586678AE7BB7B3A8A48B996C07C45C3DF230BC9B54B80FA91F34' "vgmstream-$rev"
$tex=Source texture 'https://files.pythonhosted.org/packages/d8/25/603483a6c5f0fcd694732cbb079c83a026aa4ff153278a1f400c2bdf65e7/texture2ddecoder-1.0.6.tar.gz' '88f04d8951018ac13b8dacd07e57e8adad4a6f1cfe5509646e8a1020346a81ca' 'texture2ddecoder-1.0.6'
$cmake="$Sdk/cmake/3.22.1/bin"
& "$cmake/cmake.exe" -S native -B out/native -G Ninja "-DCMAKE_MAKE_PROGRAM=$cmake/ninja.exe" "-DCMAKE_TOOLCHAIN_FILE=$Sdk/ndk/28.2.13676358/build/cmake/android.toolchain.cmake" "-DANDROID_ABI=arm64-v8a" "-DANDROID_PLATFORM=android-29" "-DCMAKE_BUILD_TYPE=Release" "-DVGM=$vgm" "-DTEX=$tex" | Out-Null
& "$cmake/cmake.exe" --build out/native --target abyss -j 6 | Select-Object -Last 10
Copy-Item out/native/libabyss.so out/tmp/lib/arm64-v8a/
Copy-Item "$vgm/COPYING" out/tmp/assets/vgmstream.txt
Copy-Item "$tex/LICENSE" out/tmp/assets/texture2ddecoder.txt
