jar:
	javac HostStats.java; jar -c -f hoststats.jar --main-class=HostStats *.class
run_from_jar:
	java -jar hoststats.jar 
install:	jar
	cp hoststats.jar ~/lib/
	cp hoststats.sh ~/scripts/hoststats
