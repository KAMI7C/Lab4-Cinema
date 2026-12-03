pipeline {
    agent any

    options {
        disableConcurrentBuilds()
    }

    parameters {
        choice(name: 'ENVIRONMENT', choices: ['dev', 'test'], description: 'Configuration profile')
        booleanParam(name: 'SIMULATE_BAD_CONFIG', defaultValue: false, description: 'Exercise deployment rollback')
        booleanParam(name: 'SIMULATE_TEST_FAILURE', defaultValue: false, description: 'Exercise deployment gating')
    }

    environment {
        DEPLOY_DIR = 'C:/JenkinsDeploy/Cinema'
    }

    stages {
        stage('Build') {
            steps {
                bat 'mvn -B clean compile'
            }
        }
        stage('Static Analysis') {
            steps {
                bat 'mvn -B checkstyle:check'
            }
        }
        stage('Test') {
            steps {
                script {
                    if (params.SIMULATE_TEST_FAILURE) {
                        bat 'mvn -B test -Dcinema.simulateTestFailure=true'
                    } else {
                        bat 'mvn -B test'
                    }
                }
            }
            post {
                always {
                    archiveArtifacts artifacts: 'target/surefire-reports/*.xml', allowEmptyArchive: true
                }
            }
        }
        stage('Package') {
            steps {
                bat 'mvn -B package -DskipTests'
                archiveArtifacts artifacts: 'target/cinema-system-1.0-SNAPSHOT.jar', fingerprint: true
            }
        }
        stage('Deploy') {
            steps {
                withCredentials([string(credentialsId: 'cinema-cancel-key', variable: 'CINEMA_CANCEL_KEY')]) {
                    powershell '''
                        if ([string]::IsNullOrWhiteSpace($env:CINEMA_CANCEL_KEY)) {
                            throw 'Cancellation credential is empty.'
                        }
                        $options = @{ Action='Deploy'; DeployDir=$env:DEPLOY_DIR; Environment=$env:ENVIRONMENT }
                        if ($env:SIMULATE_BAD_CONFIG -eq 'true') { $options.SimulateBadConfig = $true }
                        & ./scripts/deploy.ps1 @options
                    '''
                }
            }
        }
        stage('Run and Verify') {
            steps {
                withCredentials([string(credentialsId: 'cinema-cancel-key', variable: 'CINEMA_CANCEL_KEY')]) {
                    powershell '''
                        & ./scripts/deploy.ps1 -Action Verify -DeployDir $env:DEPLOY_DIR -Environment $env:ENVIRONMENT
                    '''
                }
            }
        }
    }
}
